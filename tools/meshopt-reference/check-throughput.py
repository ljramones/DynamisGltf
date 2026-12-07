"""Require a single-thread JMH decode result of at least one decimal GB/s for every native stream."""
import argparse
import csv
import math
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('corpus', type=Path)
parser.add_argument('results', type=Path)
args = parser.parse_args()
sizes = {}
for row in (args.corpus/'manifest.txt').read_text().splitlines():
    _, count, stride, name = row.split()
    sizes[name] = int(count) * int(stride)
seen = set()
failed = []
with args.results.open(newline='') as source:
    for row in csv.DictReader(source):
        name = row['Param: stream']
        if row['Benchmark'] != 'org.dynamisengine.meshopt.bench.CodecBenchmark.decode' or row['Threads'] != '1' or row['Unit'] != 'ns/op':
            raise ValueError('Expected single-thread CodecBenchmark.decode in ns/op')
        if name in seen or name not in sizes:
            raise ValueError(f'Unexpected or duplicate stream {name}')
        seen.add(name)
        score = float(row['Score'])
        if not math.isfinite(score) or score <= 0:
            raise ValueError(f'Invalid JMH score for {name}')
        rate = sizes[name] / score
        print(f'{name:15s} {sizes[name]:9d} bytes  {score:12.1f} ns/op  {rate:.3f} GB/s')
        if rate < 1.0:
            failed.append(name)
if seen != set(sizes):
    raise SystemExit(f'Missing JMH rows {sorted(set(sizes)-seen)}')
if failed:
    raise SystemExit(f'Below 1.0 GB/s: {failed}')
