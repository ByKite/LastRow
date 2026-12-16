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
args = parser.parse_args()
if not .60 < args.toolbar_y < .8 or args.seconds < 1 or not args.client.is_file():
    parser.error("Check the controller client, duration and centered toolbar position")

def guard():
    if args.lock:
        lock = json.loads(args.lock.read_text(encoding='utf-8-sig'))
        if lock['owner'] != 'lastrow' or datetime.fromisoformat(lock['expires_at']).timestamp() <= time.time() + 6:
            raise RuntimeError('Emulator lock required')

def adb(*cmd):
    guard()
    return subprocess.check_output(['adb', '-P', '5037', '-s', 'emulator-5554', *cmd],
                                   timeout=15, encoding='utf-8', errors='replace').strip()

def check():
    if adb('shell','pidof',PKG) != process:
        raise RuntimeError('Process changed')
    lines = adb('logcat','-d','--pid',process,'-v','brief','LastRow:I','LastRow3D:I','AndroidRuntime:E','*:S')
    if re.search(r'FATAL EXCEPTION|Could not |: release$|: window ', lines, re.M):
        raise RuntimeError('Check package exception log')
    return next((s.split('case=')[-1] for s in reversed(lines.splitlines()) if 'case=' in s), '')

def record(event, **values):
    print(json.dumps(dict(s=round(time.monotonic()-start,2), event=event, **values)),flush=True)

def memory():
    data=adb('shell','dumpsys','meminfo',PKG)
    m=re.search(r'TOTAL PSS:\s*(\d+)',data)
    return int(m.group(1)) if m else None

process = adb('shell','pidof',PKG)
if not process.isdecimal():
    raise RuntimeError('Start a single instance first')
start=time.monotonic()
record('start',at=datetime.now().astimezone().isoformat(), pid=process, pssKiB=memory())
# Calibrated for the three panels in their initial positions. Never blindly retry a relative move.
steps=[
    ('left',.557,0,27,-25,0,10),
    ('affected',.767,-.161,25,-25,51,10),
    ('best',.605,0,25,-70,0,0),
    ('reset',.639,0,27,0,51,12),
]
completed=0
while time.monotonic()-start < args.seconds:
    for name,x,dy,seat,cm,hit,count in steps:
        expected=f'0 seat={seat} cm={cm} lift=false heads=false rays=true hit={hit} blocked={count} best=-70'
        before=check()
        for attempt in range(1,4):
            guard()
            subprocess.run([sys.executable,str(args.client),'--port','20178','tap','--source','controller',
                            '--hand','right','--x',str(x),'--y',str(args.toolbar_y+dy),
                            '--hold-ms','180','--wait'],check=True,stdout=subprocess.DEVNULL,timeout=15)
            time.sleep(1.7)
            state=check()
            if state==before:
                time.sleep(1.5)
                state=check()
            record(name,state=state,ok=state==expected,attempt=attempt)
            if state==expected:
                break
            if state!=before or attempt==3:
                raise RuntimeError('Unexpected state. Verify input mode and panel positions before continuing.')
    completed+=1
    record('cycle',n=completed,pssKiB=memory())
record('end',pid=process,cycles=completed,actions=4*completed,at=datetime.now().astimezone().isoformat())
