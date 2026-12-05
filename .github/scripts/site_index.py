"""Build the landing page of the published test report (GitHub Pages) from Surefire XML.

Usage: site_index.py <surefire reports dir> <output dir>
Environment (set by CI, all optional): LEDGERLINE_SHA, GITHUB_SHA, GITHUB_SERVER_URL,
GITHUB_REPOSITORY, GITHUB_RUN_ID.
"""
import datetime
import glob
import html
import os
import sys
import xml.etree.ElementTree as ET

reports_dir, out_dir = sys.argv[1], sys.argv[2]
env = os.environ.get
server = env('GITHUB_SERVER_URL', 'https://github.com')
repo = env('GITHUB_REPOSITORY', 'abravebean/ledgerline-api-tests')
run_id = env('GITHUB_RUN_ID')
sha = env('GITHUB_SHA', '')
ledgerline_sha = env('LEDGERLINE_SHA', '')

keys = ('tests', 'failures', 'errors', 'skipped')
totals = dict.fromkeys(keys, 0)
rows = []
for path in sorted(glob.glob(f'{reports_dir}/TEST-*.xml')):
    root = ET.parse(path).getroot()
    counts = {k: int(root.get(k, 0)) for k in keys}
    for k in keys:
        totals[k] += counts[k]
    failed = counts['failures'] + counts['errors']
    rows.append((failed == 0, root.get('name', path).split('.')[-1], counts['tests'], failed,
                 counts['skipped'], float(root.get('time', 0))))

failed = totals['failures'] + totals['errors']
passed = totals['tests'] - failed - totals['skipped']
status = 'No results' if not rows else ('All passed' if failed == 0 else f'{failed} failed')
e = html.escape


def link(url, text):
    return f'<a href="{e(url)}">{e(text)}</a>'


meta = [f'Generated {datetime.datetime.now(datetime.timezone.utc):%Y-%m-%d %H:%M} UTC']
if sha:
    meta.append('test code ' + link(f'{server}/{repo}/commit/{sha}', sha[:12]))
if ledgerline_sha:
    meta.append('Ledgerline ' + link(f'{server}/abravebean/Bank-automation-test-bench/commit/{ledgerline_sha}', ledgerline_sha[:12]))
if run_id:
    meta.append(link(f'{server}/{repo}/actions/runs/{run_id}', 'CI run'))

table = '\n'.join(
    f'<tr class="{"ok" if ok else "bad"}"><td>{"✅" if ok else "❌"}</td><td>{e(name)}</td>'
    f'<td>{tests}</td><td>{fails}</td><td>{skipped}</td><td>{time:.1f}s</td></tr>'
    for ok, name, tests, fails, skipped, time in rows) or '<tr><td colspan="6">No results</td></tr>'

page = f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Ledgerline API tests: latest report</title>
<style>
  body {{ font: 16px/1.5 system-ui, sans-serif; max-width: 52rem; margin: 2rem auto; padding: 0 1rem; color: #1f2328; }}
  h1 {{ font-size: 1.6rem; margin-bottom: .25rem; }}
  .meta {{ color: #59636e; font-size: .9rem; }}
  .status {{ font-size: 1.2rem; font-weight: 600; }}
  table {{ border-collapse: collapse; width: 100%; margin: 1rem 0; }}
  th, td {{ text-align: left; padding: .35rem .6rem; border-bottom: 1px solid #d1d9e0; }}
  td:nth-child(n+3), th:nth-child(n+3) {{ text-align: right; }}
  tr.bad td {{ background: #ffebe9; }}
  ul.links li {{ margin: .3rem 0; }}
</style>
</head>
<body>
<h1>Ledgerline API tests: latest report</h1>
<p class="meta">{' · '.join(meta)}</p>
<p class="status">{e(status)}: {passed} passed, {failed} failed, {totals['skipped']} skipped</p>
<ul class="links">
  <li>{link('cucumber/index.html', 'Cucumber report')}: every scenario, step by step</li>
  <li>{link('mutation/index.html', 'Mutation testing report (PIT)')}: how well the framework's unit tests catch bugs in the client and helpers</li>
  <li>{link(f'{server}/{repo}', 'Source code')} · Ledgerline is a fictional demo bank; nothing here touches a real bank.</li>
</ul>
<table>
<thead><tr><th></th><th>Test class</th><th>Tests</th><th>Failed</th><th>Skipped</th><th>Time</th></tr></thead>
<tbody>
{table}
</tbody>
</table>
</body>
</html>
"""
os.makedirs(out_dir, exist_ok=True)
with open(os.path.join(out_dir, 'index.html'), 'w', encoding='utf-8') as f:
    f.write(page)
print(f'Wrote {out_dir}/index.html: {status}')
