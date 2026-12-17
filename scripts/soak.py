"""PICO Emulator 6.3.0, 2560x2558, default camera, right controller.
Set normalized toolbar Y from your capture. Resets this app's practice session.
"""
import argparse
from datetime import datetime
import json
from pathlib import Path
import re
import subprocess
import sys
import time

PKG = 'com.bykite.lastrow'
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('client', type=Path, help='Emulator test server client.py')
parser.add_argument('toolbar_y', type=float)
parser.add_argument('--lock', type=Path, help='Optional exclusive device lock JSON')
parser.add_argument('--seconds', type=int, default=1800)
parser.add_argument('--seat-x', type=float, default=.767, help='Absolute normalized X of row 6 seat 1')
parser.add_argument('--seat-y', type=float, help='Absolute normalized Y of row 6 seat 1')
parser.add_argument('--left-x', type=float, default=.568)
parser.add_argument('--best-x', type=float, default=.620)
parser.add_argument('--reset-x', type=float, default=.660)
parser.add_argument('--log', type=Path, help='Also append events to this JSONL file')
args = parser.parse_args()
if not .60 < args.toolbar_y < .8 or args.seconds < 1 or not args.client.is_file():
    parser.error("Check the controller client, duration and centered toolbar position")
seat_y = args.toolbar_y - .1575 if args.seat_y is None else args.seat_y
if not all(0 <= v <= 1 for v in (args.seat_x, seat_y, args.left_x, args.best_x, args.reset_x)):
    parser.error("Expected normalized coordinates between 0 and 1")

def guard():
    if args.lock:
        lock = json.loads(args.lock.read_text(encoding='utf-8-sig'))
        if lock['owner'] != 'lastrow' or datetime.fromisoformat(lock['expires_at']).timestamp() <= time.time() + 6:
            raise RuntimeError('Emulator lock required')

def adb(*cmd):
    # Retry only reads. A temporarily offline bridge must never replay a tap.
    for attempt in range(3):
        guard()
        try:
            return subprocess.check_output(['adb', '-P', '5037', '-s', 'emulator-5554', *cmd],
                                           timeout=15, encoding='utf-8', errors='replace',
                                           stderr=subprocess.PIPE).strip()
        except subprocess.CalledProcessError as error:
            if attempt==2 or 'device offline' not in (error.stderr or ''):
                raise
            print('ADB offline, repeating read', file=sys.stderr, flush=True)
            time.sleep(2)

def check():
    if adb('shell','pidof',PKG) != process:
        raise RuntimeError('Process changed')
    lines = adb('logcat','-d','--pid',process,'-v','brief','LastRow:I','LastRow3D:I','AndroidRuntime:E','*:S')
    if re.search(r'FATAL EXCEPTION|Could not |: release$|: window ', lines, re.M):
        raise RuntimeError('Check package exception log')
    return next((s.split('case=')[-1] for s in reversed(lines.splitlines()) if 'case=' in s), '')

def record(event, **values):
    line = json.dumps(dict(s=round(time.monotonic()-start,2), event=event, **values))
    print(line, flush=True)
    if args.log:
        with args.log.open('a', encoding='utf-8') as log:
            print(line, file=log, flush=True)

def memory():
    data=adb('shell','dumpsys','meminfo',PKG)
    m=re.search(r'TOTAL PSS:\s*(\d+)',data)
    return int(m.group(1)) if m else None

process = adb('shell','pidof',PKG)
if not process.isdecimal():
    raise RuntimeError('Start a single instance first')
start=time.monotonic()
record('start',at=datetime.now().astimezone().isoformat(), pid=process, pssKiB=memory())
def target(seat,cm,hit,count):
    return f'0 seat={seat} cm={cm} lift=false heads=false rays=false hit={hit} blocked={count} best=-70'

steps=[
    ('left',args.left_x,args.toolbar_y,target(27,-25,0,10)),
    ('affected',args.seat_x,seat_y,target(25,-25,51,10)),
    ('best',args.best_x,args.toolbar_y,target(25,-70,0,0)),
    ('reset',args.reset_x,args.toolbar_y,target(27,0,51,12)),
]
previous=steps[-1][-1]
completed=0
while time.monotonic()-start < args.seconds:
    for name,x,y,expected in steps:
        before=check()
        if before!=previous:
            raise RuntimeError(f'Cannot verify state before {name}. Reset the practice session before starting.')
        for attempt in range(1,4):
            guard()
            try:
                subprocess.run([sys.executable,str(args.client),'--port','20178','tap','--source','controller',
                                '--hand','right','--x',str(x),'--y',str(y),
                                '--hold-ms','180','--wait'],check=True,stdout=subprocess.DEVNULL,timeout=15)
            except subprocess.CalledProcessError as exc:
                record('transport',step=name,attempt=attempt,code=exc.returncode)
                # Exit 3 can follow delivery. Verify state before repeating a relative move.
                if exc.returncode!=3:
                    raise
            time.sleep(1.7)
            state=check()
            if state==before:
                time.sleep(1.5)
                state=check()
            record(name,state=state,ok=state==expected,attempt=attempt)
            if state==expected:
                previous=state
                break
            if state!=before or attempt==3:
                raise RuntimeError('Unexpected state. Verify input mode and panel positions before continuing.')
    completed+=1
    record('cycle',n=completed,pssKiB=memory())
record('end',pid=process,cycles=completed,actions=4*completed,at=datetime.now().astimezone().isoformat())
