#!/usr/bin/env python3
"""Read-only Chromium verification of the seeded caregiver UI and images."""
import importlib.util
import json
import os
from pathlib import Path
import sys
sys.dont_write_bytecode = True
from playwright.sync_api import sync_playwright

spec = importlib.util.spec_from_file_location('caregivers', Path(__file__).with_name('caregivers.py'))
cg = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cg)


def login_context(browser, login, password, width=1280):
    app = cg.App(login, password)
    context = browser.new_context(viewport={'width': width, 'height': 950})
    context.add_cookies([{'name': c.name, 'value': c.value, 'url': cg.BASE + '/'} for c in app.session.cookies])
    return app, context


def run():
    cfg = cg.env_file(Path.home() / '.config/gcare/stage-app.env')
    passwords = cg.env_file(cg.PASSWORDS)
    errors = []
    results = {}
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True, executable_path=os.environ.get('PLAYWRIGHT_CHROMIUM_EXECUTABLE'))
        for width in [1280, 390]:
            app, context = login_context(browser, 'stage-user', cfg['GCARE_USER_PASSWORD'], width)
            page = context.new_page()
            page.on('pageerror', lambda error: errors.append(str(error)))
            page.goto(cg.BASE + '/user/caregivers', wait_until='networkidle')
            page.locator('[data-table-search]').wait_for(state='visible')
            page.locator('[name=q]').fill('demo-cg-')
            page.locator('[data-table-search]').click()
            page.wait_for_function("document.querySelector('[data-table-status]').textContent.includes('15명')")
            assert page.locator('[data-caregiver-table] tbody tr').count() == 15
            for field, value in [('regionCode', 'SEOUL-GN'), ('careType', 'INFANT')]:
                page.locator(f'[name={field}]').fill(value)
                page.locator('[data-table-search]').click()
                expected = app.get('/api/caregivers', params={'q': 'demo-cg-', field: value})['total']
                page.wait_for_function('(n) => document.querySelector("[data-table-status]").textContent.includes(n+"명")', arg=expected)
                assert page.locator('[data-caregiver-table] tbody tr').count() == expected
                if field == 'regionCode':
                    page.locator(f'[name={field}]').fill('')
            page.screenshot(path=str(cg.ASSETS / f'search-{width}.png'), full_page=True)
            assert page.evaluate('document.documentElement.scrollWidth <= innerWidth'), 'Horizontal overflow'
            results[f'search-{width}'] = '15 approved rows and region/type filters passed'
            context.close()
        for i in [1, 2, 3]:
            app, context = login_context(browser, f'demo-cg-{i:02d}', passwords[f'DEMO_CG_{i:02d}_PASSWORD'])
            page = context.new_page()
            page.on('pageerror', lambda error: errors.append(str(error)))
            page.goto(cg.BASE + '/caregiver/credentials', wait_until='networkidle')
            page.wait_for_function('(n) => document.querySelector("[data-table-status]").textContent.includes(n+"건")', arg=i)
            page.wait_for_function('Array.from(document.querySelectorAll(".credential-thumbnail")).every(img=>img.complete && img.naturalWidth>0)')
            assert page.locator('.credential-thumbnail').count() == min(i, 2)
            page.screenshot(path=str(cg.ASSETS / f'credentials-{i:02d}.png'), full_page=True)
            rows = app.get('/api/caregiver/credentials')['items']
            image = next(r for r in rows if r['mediaType'].startswith('image/'))
            url = cg.BASE + '/api/caregiver/credentials/versions/' + image['credentialId'] + '/content?variant=display'
            # The app provides thumbnails; display variants use attachment responses.
            # Render the authenticated bytes as an image to verify actual browser decoding.
            page.evaluate("async url => { const r=await fetch(url); if(!r.ok) throw Error('Display fetch failed'); const img=document.createElement('img'); img.id='demo-display-check'; img.style.maxWidth='100%'; img.src=URL.createObjectURL(await r.blob()); document.querySelector('main').append(img); }", url)
            page.wait_for_function('document.querySelector("#demo-display-check")?.naturalWidth>0')
            page.locator('#demo-display-check').screenshot(path=str(cg.ASSETS / f'display-{i:02d}.png'))
            results[f'credentials-{i:02d}'] = 'thumbnails and display decoded in Chromium'
            context.close()
        browser.close()
    assert not errors, 'Browser errors: ' + json.dumps(errors, ensure_ascii=False)
    (cg.ASSETS / 'browser-verification.json').write_text(json.dumps(results, ensure_ascii=False, indent=2))
    print(json.dumps(results, ensure_ascii=False))


if __name__ == '__main__':
    try:
        run()
    except Exception as error:
        print(type(error).__name__ + ': ' + str(error)[:1500], file=sys.stderr)
        sys.exit(1)
