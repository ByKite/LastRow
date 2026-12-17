"""Compare PICO CLI reports and the complete matching LastRow logcat excerpts.

Usage: python drag_report.py single1.json single2.json single3.json
Supply drag.txt / all.txt cut to the corresponding run. Legacy *-only.txt is
accepted when the exact .txt is absent. The CLI and drag windows may differ.
"""
import argparse
import json
from math import ceil, isfinite
from pathlib import Path
import re
from statistics import mean, median


def fps_summary(samples):
    if not samples:
        return 'N/A'
    values = sorted(samples)
    rank = (len(values)-1)*.05
    lo, hi = int(rank), ceil(rank)
    p5 = values[lo] + (values[hi]-values[lo])*(rank-lo)
    return (f'avg={mean(values):.2f} P5={p5:.2f} min={values[0]:g} '
            f'>=59={sum(n >= 59 for n in values)}/{len(values)}')


def metric(rows, key):
    all_values, observed = [], []
    filled = 0
    for r in rows:
        if r.get(key) is None:
            continue
        value = float(str(r[key]).rstrip('%'))
        if not isfinite(value) or value < 0:
            raise ValueError(f'Invalid {key} value')
        all_values.append(value)
        if key in (r.get('filledFields') or ()):
            filled += 1
        else:
            observed.append(value)
    def summary(values):
        if key.endswith('Fps'):
            return fps_summary(values)
        return f'avg={mean(values):.2f}%' if values else 'N/A'
    print(f'  {key:9} n={len(all_values)}/{len(rows)} filled={filled}  {summary(all_values)}')
    if filled:
        print(f'    without filledFields n={len(observed)}  {summary(observed)}')


def latency(values):
    if not values:
        return 'N/A'
    p95 = sorted(values)[ceil(len(values)*.95)-1]
    return f'{median(values)/1000:.3f}/{p95/1000:.3f}'


def callbacks(lines):
    pending = None
    events = []
    changes = unmatched = 0
    for line in lines:
        tag = re.search(r'\b(LastRow(?:Perf)?)\b(?:\s*\(\s*(\d+)\))?\s*:', line)
        if not tag:
            continue
        perf = tag[1] == 'LastRowPerf'
        if ('modelUs=' if perf else 'case=') not in line:
            continue
        fields = dict(re.findall(r'\b(\w+)=(-?\d+)\b', line))
        key = (tag[2], fields['seat'], fields['cm'])
        if not perf:
            changes += 1
            pending = key
        elif pending != key:
            unmatched += 1
        else:
            model, seat, submit = (int(fields[k]) for k in ('modelUs','seatUs','submitUs'))
            if not (0 <= submit <= model and seat >= 0):
                raise ValueError('Invalid LastRowPerf timings')
            events.append((model, seat, submit, max(model, seat)))
            pending = None
    return changes, events, unmatched


def read_run(path):
    data = json.loads(path.read_text(encoding='utf-8-sig'))
    rows = data['rawData']
    if not isinstance(rows, list) or not rows:
        raise ValueError('Expected non-empty CLI rawData')
    log = path.with_suffix('.txt')
    if not log.is_file():
        log = path.with_name(path.stem+'-only.txt')
    if not log.is_file():
        raise ValueError('Missing companion log excerpt')
    changes, events, unmatched = callbacks(log.read_text(encoding='utf-8-sig').splitlines())
    return rows, changes, events, unmatched


def report(paths):
    rows = []
    changes = unmatched = 0
    events = []
    for path in paths:
        sample, n, pairs, extra = read_run(path)
        rows.extend(sample)
        changes += n
        events.extend(pairs)
        unmatched += extra
    print('Combined runs',len(paths))
    for key in ('appFps','sysFps','appCpu','systemCpu'):
        metric(rows,key)
    rate = f'{len(events)/changes:.1%}' if changes else 'N/A'
    print(f'  paired={len(events)}/{changes} ({rate}) unmatchedPerf={unmatched}')
    if events:
        print('  ms P50/P95', *(f'{key}={latency(col)}' for key,col in
              zip(('model','seat','submit','both'),zip(*events))))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('reports',nargs='+',type=Path)
    try:
        report(parser.parse_args().reports)
    except (OSError, ValueError, KeyError, TypeError) as error:
        parser.error(str(error))
