#!/usr/bin/env python3
"""Uploads the course videos listed in videos.json to Rmzn Tutor and links them to their topics.

Uses the same API as the teacher's «Видеолекции» screen, so it works against a local backend or production alike:

    python3 tools/videos/upload_videos.py --base-url http://127.0.0.1:8080 --login <teacher> --videos /root/videos

The password is asked for (or taken from RMZN_PASSWORD). <--videos>/<file from videos.json> must exist; missing files are
skipped (a video still in production can be uploaded later by running the script again). A video whose title and course
already exist is left as it is — its topics are brought up to date from videos.json; --replace-files uploads the file again.
--dry-run only prints what would happen. Only the Python standard library is needed.
"""
import argparse
import getpass
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent


class Api:
    def __init__(self, base: str):
        self.base = base.rstrip('/')
        self.cookie = None

    def call(self, method: str, path: str, body=None, raw=None, content_type='application/json', length=None):
        headers = {'Accept': 'application/json'}
        if self.cookie:
            headers['Cookie'] = self.cookie
        data = None
        if body is not None:
            data = json.dumps(body).encode()
            headers['Content-Type'] = 'application/json'
        elif raw is not None:
            data = raw
            headers['Content-Type'] = content_type
            if length is not None:
                headers['Content-Length'] = str(length)
        request = urllib.request.Request(self.base + '/api' + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=3600) as response:
                # The session cookie is Secure in production; send it back by hand so plain http://127.0.0.1 works too.
                for header in response.headers.get_all('Set-Cookie') or []:
                    if header.startswith('adaptive_session='):
                        self.cookie = header.split(';', 1)[0]
                text = response.read().decode()
                return json.loads(text) if text else None
        except urllib.error.HTTPError as e:
            raise SystemExit(f'{method} {path}: HTTP {e.code} {e.read().decode(errors="replace")[:300]}')


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--base-url', required=True, help='e.g. http://127.0.0.1:8080 on rmzn.net, or https://rmzn.net')
    parser.add_argument('--login', required=True, help='a teacher (ADMIN) login')
    parser.add_argument('--videos', required=True, type=Path, help='folder with python/*.ru.mp4 and java/*.ru.mp4')
    parser.add_argument('--list', type=Path, default=HERE / 'videos.json')
    parser.add_argument('--replace-files', action='store_true', help='upload the file again for videos that exist')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()

    plan = json.loads(args.list.read_text())
    api = Api(args.base_url)
    password = os.environ.get('RMZN_PASSWORD') or getpass.getpass(f'Password for {args.login}: ')
    api.call('POST', '/auth/login', {'login': args.login, 'password': password})
    listing = api.call('GET', '/admin/videos')
    existing = {(v['language'], v['title']): v for v in listing['videos']}
    known = {s['code'] for s in listing['skills']}
    print(f"Server folder: {listing['storage']['dir']}, free: {(listing['storage']['freeBytes'] or 0) / 2**30:.1f} GB")

    done = skipped = 0
    for item in plan:
        path = args.videos / item['file']
        unknown = [s for s in item['skills'] if s not in known]
        if unknown:
            print(f"! {item['file']}: topics unknown on this server {unknown}, skipped")
            skipped += 1
            continue
        if not path.is_file():
            print(f"- {item['file']}: no file, skipped")
            skipped += 1
            continue
        size = path.stat().st_size
        video = existing.get((item['language'], item['title']))
        action = 'update topics' if video else 'create'
        upload = not video or not video['uploaded'] or args.replace_files
        print(f"+ {item['file']} ({size / 2**20:.0f} MB): {action}{', upload' if upload else ''} — {item['title']} — {len(item['skills'])} topics")
        if args.dry_run:
            continue
        meta = {'title': item['title'], 'language': item['language'], 'description': item.get('description', ''), 'skills': item['skills']}
        video = api.call('PATCH', f"/admin/videos/{video['id']}", meta) if video else api.call('POST', '/admin/videos', meta)
        if upload:
            with path.open('rb') as f:
                video = api.call('PUT', f"/admin/videos/{video['id']}/file", raw=f, content_type='video/mp4', length=size)
            print(f"  uploaded: {video['durationSeconds']:.0f} s")
        subtitles = path.with_name(path.name.replace('.mp4', '.vtt'))
        if subtitles.is_file() and (upload or not video['subtitles']):
            api.call('PUT', f"/admin/videos/{video['id']}/subtitles", raw=subtitles.read_bytes(), content_type='text/vtt')
            print('  subtitles uploaded')
        done += 1
    print(f'Done: {done}, skipped: {skipped}')


if __name__ == '__main__':
    sys.exit(main())
