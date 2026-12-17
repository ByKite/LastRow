"""PICO Emulator 6.3.0. Record a 20 s CLI sample with an alternating drag test.
Use the default camera, right controller, 2560x2558 and an exclusive emulator.
Run on the first lesson, row 6 seat 3. This changes the rehearsal position.
"""
import argparse
from datetime import datetime
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time

PKG = 'com.bykite.lastrow'
DEVICE = 'emulator-5554'


def paths(y, dense, x=.789):
    if not .4 < y < .8 or not .6 < x < .875:
        raise ValueError('Check the normalized start of the gesture on the position bar')
    steps, ms = (60, 1000) if dense else (12, 720)
    batch = []
    for i in range(14):
        points = []
        for j in range(steps+1):
            u = (steps-j if i % 2 else j)/steps
            points.append(dict(x=x+.125*u, y=y+.008*u, atMs=round(j*ms/steps)))
        batch.append(points)
    return batch


def extract(before, after):
    if not before:
        return after
    # logcat is a ring buffer. Never count an earlier gesture in this sample.
    for i, line in enumerate(after):
        if line == before[-1]:
            return after[i+1:]
    raise ValueError('Previous log marker expired. Repeat the sample.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('client', type=Path, help='Emulator test server client.py')
    parser.add_argument('y', type=float, help='Normalized Y of the left endpoint')
    parser.add_argument('--x', type=float, default=.789, help='Normalized X of the left endpoint')
    parser.add_argument('report', type=Path, help='New output .json path')
    parser.add_argument('--dense', action='store_true', help='61 points in 1 s per stroke')
    parser.add_argument('--lock', type=Path, help='Optional exclusive device lock JSON')
    args = parser.parse_args()
    batch = paths(args.y,args.dense,args.x)
    cli = shutil.which('pico-cli')
    if not cli or not args.client.is_file() or args.report.suffix != '.json':
        parser.error('Check client, pico-cli and output path')
    log = args.report.with_suffix('.log')
    trace = args.report.with_suffix('.txt')
    if any(p.exists() for p in (args.report,log,trace)):
        parser.error('Choose an unused report name')

    def guard():
        if args.lock:
            info = json.loads(args.lock.read_text(encoding='utf-8-sig'))
            if info['owner'] != 'lastrow' or datetime.fromisoformat(info['expires_at']).timestamp() <= time.time()+8:
                raise RuntimeError('Emulator lock required')

    def adb(*cmd):
        guard()
        return subprocess.check_output(['adb','-P','5037','-s',DEVICE,*cmd],timeout=10,
                                       encoding='utf-8',errors='replace').strip()

    pid = adb('shell','pidof',PKG)
    if not pid.isdecimal() or adb('shell','getprop','debug.sprt.fps.log') != '1':
        parser.error('Start the app and enable SPR FPS logging before profiling')

    def lines():
        return adb('logcat','-d','--pid',pid,'-v','time','LastRow:I','LastRowPerf:I',
                   'LastRow3D:I','AndroidRuntime:E','*:S').splitlines()

    before = lines()
    start = time.monotonic()
    with log.open('xb') as stream:
        perf = subprocess.Popen([cli,'perf','live','run','--device',DEVICE,'--package',PKG,
                                 '--duration','20','--save','--output',str(args.report)],
                                stdout=stream,stderr=subprocess.STDOUT)
        try:
            for path in batch:
                guard()
                result = subprocess.run([sys.executable,str(args.client),'--port','20178','drag',
                                '--source','controller','--hand','right','--path','-',
                                '--hold-before-ms','170','--hold-after-ms','100','--wait'],
                               input=json.dumps(path),text=True,stdout=subprocess.PIPE,timeout=12)
                if result.returncode:
                    raise RuntimeError(f'Controller exited with {result.returncode}. {result.stdout}')
                time.sleep(.4 if not args.dense else .1)
        finally:
            code = perf.wait(timeout=40)
    if code or not args.report.is_file() or adb('shell','pidof',PKG)!=pid:
        raise RuntimeError('Capture failed or process changed')
    sample = extract(before,lines())
    trace.write_text('\n'.join(sample)+'\n',encoding='utf-8')
    if any(re.search(r'FATAL EXCEPTION|Could not |stream .* failed',s) for s in sample):
        raise RuntimeError('Inspect application errors or mesh fallback')
    shifts = [int(m[1]) for s in sample if (m:=re.search(r'case=0 seat=27 cm=(-?\d+)',s))]
    if not shifts or min(shifts)>-60 or max(shifts)<60:
        raise RuntimeError('Check coordinates and default seating')
    print(f'{len(batch)} gestures, {len(shifts)} changes, {min(shifts)}..{max(shifts)} cm, '
          f'{time.monotonic()-start:.1f} s. See {args.report} and {trace}.')


if __name__ == '__main__':
    main()
