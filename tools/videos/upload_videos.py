#!/usr/bin/env python3
"""Uploads the course videos listed in videos.json to Rmzn Tutor and links them to their topics.

Uses the same API as the teacher's «Видеолекции» screen, so it works against a local backend or production alike:

    python3 tools/videos/upload_videos.py --base-url http://127.0.0.1:8080 --login <teacher> --videos /root/videos

The password is asked for (or taken from RMZN_PASSWORD). --videos holds python/ and java/. A video is found there by its
slug: «<slug> — <narrator>.ru.mp4» or «<slug>.ru.mp4» (previews *preview_720p* are ignored, two names of one file — hard
links or copies of the same size and content — count once). If RENAMES.tsv (old<TAB>new, as in the shared video folder) lies
in --videos or is given with --renames, an old slug renamed there is looked for too. Missing files are skipped, so a video still
in production can be uploaded by running the script again.

A video already on the server is never created twice: it is matched by course and title, then by an earlier title
(«oldTitles» in videos.json), then by the size of an uploaded file. Its title, description and topics are brought up to date
from videos.json; the file is uploaded only if it has none yet (--replace-files uploads it again). New videos are created in
the order of videos.json — students see the videos of a topic in that order (overview first, the detailed one after).
--dry-run only prints what would happen. Only the Python standard library is needed.
"""
import argparse
import csv
import getpass
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
FOLDER = {'PYTHON': 'python', 'JAVA': 'java'}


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


def slug_of(name: str):
    """«py-dict — Иса Сулейманов.ru.mp4» or «py-dict.ru.mp4» -> py-dict; previews and other files -> None."""
    if 'preview' in name or not name.endswith('.ru.mp4'):
        return None
    return re.split(r'\s+—\s+|\.ru\.mp4$', name, maxsplit=1)[0].strip() or None


def renamed_slugs(path: Path):
    """new slug -> old slugs from RENAMES.tsv (columns old, new: paths like java/x.ru.mp4)."""
    result = {}
    if not path or not path.is_file():
        return result
    with path.open(newline='', encoding='utf-8') as f:
        for row in csv.DictReader(f, delimiter='\t'):
            old, new = slug_of(Path(row.get('old') or '').name), slug_of(Path(row.get('new') or '').name)
            if old and new and old != new:
                result.setdefault(new, set()).add(old)
    return result


def find_file(folder: Path, slugs):
    """The one file of these slugs in the folder; None — none; a list of names — several different files (ambiguous)."""
    if not folder.is_dir():
        return None
    files = {}
    for path in sorted(folder.iterdir()):
        if path.is_file() and slug_of(path.name) in slugs:
            st = path.stat()
            key = (st.st_dev, st.st_ino)
            # a hard link or an identical copy under the old name is the same video; keep the new name («slug — narrator»)
            same = next((k for k, p in files.items() if k == key or (p.stat().st_size == st.st_size and same_content(p, path))), None)
            if same is None:
                files[key] = path
            elif ' — ' in path.name and ' — ' not in files[same].name:
                files[same] = path
    if not files:
        return None
    if len(files) > 1:
        return [p.name for p in files.values()]
    return next(iter(files.values()))


def same_content(a: Path, b: Path, chunk=1 << 20):
    with a.open('rb') as fa, b.open('rb') as fb:
        while True:
            x, y = fa.read(chunk), fb.read(chunk)
            if x != y:
                return False
            if not x:
                return True


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--base-url', required=True, help='e.g. http://127.0.0.1:8080 on rmzn.net, or https://rmzn.net')
    parser.add_argument('--login', required=True, help='a teacher (ADMIN) login')
    parser.add_argument('--videos', required=True, type=Path, help='folder with python/ and java/')
    parser.add_argument('--list', type=Path, default=HERE / 'videos.json')
    parser.add_argument('--renames', type=Path, help='RENAMES.tsv (default: <videos>/RENAMES.tsv if it exists)')
    parser.add_argument('--replace-files', action='store_true', help='upload the file again for videos that exist')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()

    plan = json.loads(args.list.read_text(encoding='utf-8'))
    renames = renamed_slugs(args.renames or args.videos / 'RENAMES.tsv')
    api = Api(args.base_url)
    password = os.environ.get('RMZN_PASSWORD') or getpass.getpass(f'Password for {args.login}: ')
    api.call('POST', '/auth/login', {'login': args.login, 'password': password})
    listing = api.call('GET', '/admin/videos')
    videos = listing['videos']
    known = {s['code'] for s in listing['skills']}
    print(f"Server folder: {listing['storage']['dir']}, free: {(listing['storage']['freeBytes'] or 0) / 2**30:.1f} GB, videos there: {len(videos)}")

    taken, files_used = set(), {}
    done = skipped = 0
    for item in plan:
        slug, language = item['slug'], item['language']
        slugs = {slug, *item.get('aliases', []), *renames.get(slug, ())}
        unknown = [s for s in item['skills'] if s not in known]
        if unknown:
            print(f"! {slug}: topics unknown on this server {unknown}, skipped")
            skipped += 1
            continue
        path = find_file(args.videos / FOLDER[language], slugs)
        if isinstance(path, list):
            print(f"! {slug}: several different files {path}, skipped")
            skipped += 1
            continue
        if path is None:
            print(f"- {slug}: no file, skipped")
            skipped += 1
            continue
        st = path.stat()
        if (st.st_dev, st.st_ino) in files_used:
            print(f"! {slug}: {path.name} is already the file of {files_used[(st.st_dev, st.st_ino)]}, skipped")
            skipped += 1
            continue
        files_used[(st.st_dev, st.st_ino)] = slug
        size = st.st_size
        titles = [item['title'], *item.get('oldTitles', [])]
        free = [v for v in videos if v['language'] == language and v['id'] not in taken]
        video = (next((v for t in titles for v in free if v['title'] == t), None)
                 or next((v for v in free if v['uploaded'] and v.get('sizeBytes') == size), None))
        if video:
            taken.add(video['id'])
        action = f"update #{video['id']}" if video else 'create'
        upload = not video or not video['uploaded'] or args.replace_files
        print(f"+ {slug}: {path.name} ({size / 2**20:.0f} MB): {action}{', upload' if upload else ''} — {item['title']} — {len(item['skills'])} topics")
        if args.dry_run:
            done += 1
            continue
        meta = {'title': item['title'], 'language': language, 'description': item.get('description', ''), 'skills': item['skills']}
        video = api.call('PATCH', f"/admin/videos/{video['id']}", meta) if video else api.call('POST', '/admin/videos', meta)
        taken.add(video['id'])
        if upload:
            with path.open('rb') as f:
                video = api.call('PUT', f"/admin/videos/{video['id']}/file", raw=f, content_type='video/mp4', length=size)
            print(f"  uploaded: {video['durationSeconds']:.0f} s")
        subtitles = path.with_name(path.name.replace('.mp4', '.vtt'))
        if subtitles.is_file() and (upload or not video['subtitles']):
            api.call('PUT', f"/admin/videos/{video['id']}/subtitles", raw=subtitles.read_bytes(), content_type='text/vtt')
            print('  subtitles uploaded')
        done += 1
    left = [v for v in videos if v['id'] not in taken]
    print(f"{'Would do' if args.dry_run else 'Done'}: {done}, skipped: {skipped}"
          + (f"; on the server and not in the list: {', '.join('#%s %s' % (v['id'], v['title']) for v in left)}" if left else ''))


if __name__ == '__main__':
    sys.exit(main())
