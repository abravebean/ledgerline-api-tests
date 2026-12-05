"""Mutation score from PIT's mutations.xml: Markdown for the job summary, and optionally a
shields.io endpoint badge (JSON) for the README.

Usage: mutation_score.py <target/pit-reports/mutations.xml> [badge.json]

Score = detected / (all mutants that compiled), as PIT reports it. Detected means a test failed
(KILLED), or the mutant hung or crashed the test run (TIMED_OUT, MEMORY_ERROR, RUN_ERROR).
"""
import collections
import json
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
badge_path = sys.argv[2] if len(sys.argv) > 2 else None

try:
    mutations = list(ET.parse(path).getroot().iter('mutation'))
except FileNotFoundError:
    print('## Mutation testing\n\nNo PIT report found: the mutation run did not finish.')
    sys.exit(1)

by_status = collections.Counter(m.get('status') for m in mutations)
viable = [m for m in mutations if m.get('status') != 'NON_VIABLE']
detected = sum(1 for m in viable if m.get('detected') == 'true')
total = len(viable)
score = round(100 * detected / total) if total else 0

per_class = collections.defaultdict(lambda: [0, 0])
for m in viable:
    cls = m.findtext('mutatedClass', '?').split('.')[-1]
    per_class[cls][1] += 1
    if m.get('detected') == 'true':
        per_class[cls][0] += 1

print('## Mutation testing (PIT)\n')
print(f'**{score}%** of {total} mutants detected ({detected} killed or timed out, '
      f"{by_status.get('SURVIVED', 0)} survived, {by_status.get('NO_COVERAGE', 0)} not covered)\n")
print('| Class | Detected | Mutants | Score |\n|---|---|---|---|')
for cls, (d, t) in sorted(per_class.items()):
    print(f'| {cls} | {d} | {t} | {round(100 * d / t)}% |')
print()

survivors = [m for m in viable if m.get('status') in ('SURVIVED', 'NO_COVERAGE')]
if survivors:
    print('<details><summary>Surviving mutants</summary>\n')
    for m in survivors[:50]:
        cls = m.findtext('mutatedClass', '?').split('.')[-1]
        print(f"- `{cls}.{m.findtext('mutatedMethod', '?')}` line {m.findtext('lineNumber', '?')}: "
              f"{m.findtext('description', '').strip()} ({m.get('status')})")
    print('\n</details>')

print(f'::notice title=Mutation score::{score}% ({detected}/{total} mutants detected)', file=sys.stderr)

if badge_path:
    color = 'brightgreen' if score >= 80 else 'yellow' if score >= 60 else 'red'
    with open(badge_path, 'w', encoding='utf-8') as f:
        json.dump({'schemaVersion': 1, 'label': 'mutation score', 'message': f'{score}%', 'color': color}, f)
