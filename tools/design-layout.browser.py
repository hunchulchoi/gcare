#!/usr/bin/env python3
"""Read-only KRDS layout checks against BrowserFixtureServer; no business writes."""
import argparse
import json
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--url', required=True, help='BrowserFixtureServer origin, without context path')
parser.add_argument('--output', default='/tmp/gcare-design-review')
parser.add_argument('--widths', default='1440,820,390,320')
args = parser.parse_args()
out = Path(args.output)
out.mkdir(parents=True, exist_ok=True)
paths = ['/', '/login', '/account', '/sitemap', '/user', '/admin', '/caregiver',
         '/account/consents', '/user/children', '/user/care-demands', '/user/caregivers',
         '/caregiver/profile', '/caregiver/credentials', '/caregiver/calendar',
         '/admin/statistics', '/admin/review-categories']
failures, report = [], []
with sync_playwright() as p:
    browser = p.chromium.launch(headless=True, executable_path=os.environ.get('PLAYWRIGHT_CHROMIUM_EXECUTABLE'))
    for width in map(int, args.widths.split(',')):
        context = browser.new_context(viewport={'width': width, 'height': 1000}, reduced_motion='reduce')
        for index, path in enumerate(paths):
            page = context.new_page()
            errors = []
            page.on('pageerror', lambda e: errors.append(str(e)))
            response = page.goto(args.url.rstrip('/') + path, wait_until='networkidle')
            # Empty fixtures may show a useful empty/error state; layout remains testable.
            data = page.evaluate('''() => {
                const main=document.querySelector('main'), rect=main.getBoundingClientRect(), style=getComputedStyle(main);
                const inner=rect.width-parseFloat(style.paddingLeft)-parseFloat(style.paddingRight);
                const menu=document.querySelector('main nav .workspace-menu');
                const login=document.querySelector('form[action$="/login"]');
                const filters=document.querySelector('.table-filters');
                return {width:innerWidth, scroll:document.documentElement.scrollWidth,
                  footerBottom:document.querySelector('footer').getBoundingClientRect().bottom,
                  footerTop:document.querySelector('footer').getBoundingClientRect().top,
                  contentBottom:rect.top+main.scrollHeight,
                  headings:[...main.querySelectorAll('h2')].filter(e=>e.getBoundingClientRect().width>0).map(e=>parseFloat(getComputedStyle(e).fontSize)),
                  menuRatio:menu ? menu.getBoundingClientRect().width/inner : null,
                  loginWidth:login?.getBoundingClientRect().width,
                  paragraphWrap:main.querySelector('p') ? getComputedStyle(main.querySelector('p')).wordBreak : null,
                  filtersPadding:filters ? parseFloat(getComputedStyle(filters).paddingTop) : null,
                  scrollRegions:[...document.querySelectorAll('.krds-table-wrap.scroll')].map(e=>({right:e.getBoundingClientRect().right,width:e.clientWidth,scroll:e.scrollWidth,focusable:e.tabIndex===0})),
                  textareas:[...document.querySelectorAll('textarea.krds-input')].filter(e=>e.getBoundingClientRect().width>0).map(e=>e.getBoundingClientRect().height)};
            }''')
            checks = [
                (response.status == 200, 'page HTTP 200'),
                (data['scroll'] <= width, 'no document overflow'),
                (data['footerBottom'] >= 999, 'footer reaches viewport bottom'),
                (data['footerTop'] >= data['contentBottom']-1, 'footer stays below all main content'),
                (all(h >= (22 if width < 768 else 24) for h in data['headings']), 'visible section heading hierarchy'),
                (data['menuRatio'] is None or data['menuRatio'] >= .95, 'service menus use content width'),
                (data['loginWidth'] is None or data['loginWidth'] <= 560, 'login fields remain readable width'),
                (data['paragraphWrap'] in (None, 'keep-all'), 'Korean prose keeps words together'),
                (data['filtersPadding'] is None or data['filtersPadding'] >= 16, 'filter conditions have separated surface'),
                (all(r['right'] <= width+1 and r['focusable'] for r in data['scrollRegions']), 'tables scroll within keyboard-accessible regions'),
                (all(h >= 80 for h in data['textareas']), 'multiline input is not clipped to single line'),
                (not errors, 'no page errors: ' + '; '.join(errors))]
            for passed, label in checks:
                if not passed:
                    failures.append(f'{width} {path}: {label}')
            page.locator('.skip-link').focus()
            skip = page.locator('.skip-link').bounding_box()
            if not skip or skip['y'] < 0:
                failures.append(f'{width} {path}: skip link visible on focus')
            page.locator('.skip-link').evaluate('e => e.blur()')
            page.screenshot(path=str(out / f'{width}-{index:02d}.png'), full_page=True)
            report.append({'path': path, 'metrics': data})
            page.close()
        context.close()
    browser.close()
(out / 'report.json').write_text(json.dumps({'failures': failures, 'pages': report}, ensure_ascii=False, indent=2))
print(json.dumps({'checks': len(report), 'failures': failures}, ensure_ascii=False))
raise SystemExit(1 if failures else 0)
