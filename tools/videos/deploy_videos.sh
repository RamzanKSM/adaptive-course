#!/usr/bin/env bash
# Puts the course videos from vm17329 into production rmzn.net. Run it on the owner's Mac from the repository checkout:
#
#     tools/videos/deploy_videos.sh <teacher login> [ssh address of vm17329, default vm17329]
#
# The Mac needs ssh to both machines (vm17329 and root@rmzn.net); the videos go vm17329 -> Mac -> rmzn.net as one tar
# stream, nothing is stored on the Mac. Steps:
#   1. checks the password and that production already has the video lectures (the API answers): no upload otherwise;
#   2. checks the free space on rmzn.net;
#   3. copies python/ and java/ «<slug> — <narrator>.ru.mp4» (no *preview_720p*, no old hard-link names) into /root/videos;
#   4. runs upload_videos.py of THIS checkout (with its videos.json) on the server: a dry run first, then asks, then for real;
#   5. shows what is on the server now and removes /root/videos (also when stopped half-way).
# No database backup and no code deploy here: the upload only adds rows and files through the app's API. Deploy the code
# (with its backup, see .claude/skills/deploy) first if production does not have the video lectures yet.
set -euo pipefail

LOGIN=${1:-}
VM=${2:-vm17329}
SERVER=${RMZN_SERVER:-root@rmzn.net}
SRC=${VIDEO_SRC:-/home/claudeui/Shared/video}
DEST=${VIDEO_DEST:-/root/videos}
URL=${RMZN_URL:-http://127.0.0.1:8080}
HERE=$(cd "$(dirname "$0")" && pwd)

if [ -z "$LOGIN" ]; then
  echo "Запуск: $0 <логин преподавателя> [ssh-адрес vm17329, по умолчанию vm17329]" >&2
  exit 2
fi
for f in upload_videos.py videos.json; do
  [ -f "$HERE/$f" ] || { echo "Нет $HERE/$f" >&2; exit 2; }
done

COPIED=0
cleanup() {
  if [ "$COPIED" = 1 ]; then
    echo "Удаляю $DEST на сервере…"
    ssh -n "$SERVER" "rm -rf $DEST" || echo "Не удалось удалить $DEST — удали сам: ssh $SERVER 'rm -rf $DEST'" >&2
  fi
}
trap cleanup EXIT

# Runs upload_videos.py on the server; the password goes through stdin, never on a command line.
upload() {
  printf '%s\n' "$PASSWORD" | ssh "$SERVER" \
    "read -r RMZN_PASSWORD; export RMZN_PASSWORD; cd $DEST && python3 -u upload_videos.py --base-url $URL --login $(printf %q "$LOGIN") --videos $DEST --list $DEST/videos.json $*"
}

read -rs -p "Пароль преподавателя $LOGIN на rmzn.net: " PASSWORD
echo

echo "== 1. Проверяю вход и видеолекции на сервере"
COPIED=1
ssh -n "$SERVER" "rm -rf $DEST && mkdir -p $DEST/python $DEST/java"
ssh "$SERVER" "cat > $DEST/upload_videos.py" < "$HERE/upload_videos.py"
ssh "$SERVER" "cat > $DEST/videos.json" < "$HERE/videos.json"
if ! CHECK=$(upload --dry-run 2>&1); then
  echo "$CHECK" | tail -5
  echo "Не получилось: неверный логин/пароль или на rmzn.net ещё нет видеолекций (тогда сначала бэкап и деплой кода)." >&2
  exit 1
fi
echo "$CHECK" | head -1

echo "== 2. Место"
read -r COUNT BYTES < <(ssh -n "$VM" "cd $SRC && find python java -maxdepth 1 -type f -name '* — *.ru.mp4' ! -name '*preview_720p*' -printf '%s\n' | awk '{n++; s+=\$1} END {print n+0, s+0}'")
[ "$COUNT" -gt 0 ] || { echo "На $VM в $SRC нет роликов «slug — имя.ru.mp4»" >&2; exit 1; }
# /root/videos holds a copy while uploading and the app's volume keeps another one: room for both plus 500 MB.
read -r FREE_ROOT FREE_DOCKER SAME < <(ssh -n "$SERVER" 'a=$(df -B1 --output=avail /root | tail -1); b=$(df -B1 --output=avail /var/lib/docker | tail -1); [ "$(stat -c %d /root)" = "$(stat -c %d /var/lib/docker)" ] && s=1 || s=0; echo $a $b $s')
MARGIN=$((500 * 1024 * 1024))
gb() { awk -v b="$1" 'BEGIN {printf "%.1f ГБ", b / 1073741824}'; }
echo "Роликов: $COUNT, $(gb "$BYTES"). Свободно на сервере: /root $(gb "$FREE_ROOT"), /var/lib/docker $(gb "$FREE_DOCKER")."
if [ "$SAME" = 1 ]; then NEED_ROOT=$((2 * BYTES + MARGIN)); else NEED_ROOT=$((BYTES + MARGIN)); fi
if [ "$FREE_ROOT" -lt "$NEED_ROOT" ] || [ "$FREE_DOCKER" -lt $((BYTES + MARGIN)) ]; then
  echo "Мало места: нужно $(gb "$NEED_ROOT") на диске с /root и $(gb $((BYTES + MARGIN))) на диске с /var/lib/docker." >&2
  exit 1
fi

echo "== 3. Копирую ролики $VM -> $SERVER:$DEST (около $(gb "$BYTES"), несколько минут)"
ssh -n "$VM" "cd $SRC && { find python java -maxdepth 1 -type f -name '* — *.ru.mp4' ! -name '*preview_720p*' -print0; [ -f RENAMES.tsv ] && printf 'RENAMES.tsv\\0'; true; } | tar --null -T - -cf -" \
  | ssh "$SERVER" "tar -C $DEST -xf -"
read -r GOT_COUNT GOT_BYTES < <(ssh -n "$SERVER" "cd $DEST && find python java -maxdepth 1 -type f -name '*.ru.mp4' -printf '%s\n' | awk '{n++; s+=\$1} END {print n+0, s+0}'")
if [ "$GOT_COUNT" != "$COUNT" ] || [ "$GOT_BYTES" != "$BYTES" ]; then
  echo "Скопировалось не всё: $GOT_COUNT файлов, $GOT_BYTES байт вместо $COUNT, $BYTES." >&2
  exit 1
fi
echo "Скопировано: $GOT_COUNT файлов, $(gb "$GOT_BYTES")."

echo "== 4. Пробный прогон (ничего не меняет)"
upload --dry-run
echo
read -r -p "Загрузить по-настоящему? [y/N] " ANSWER
case "$ANSWER" in
  y|Y|yes|д|Д|да) ;;
  *) echo "Не загружаю."; exit 0 ;;
esac
upload

echo "== 5. Что теперь на сервере"
ssh -n "$SERVER" "python3 - <<'PY'
import sqlite3
db = sqlite3.connect('file:/var/lib/docker/volumes/adaptive-course_adaptive-data/_data/adaptive-tutor.db?mode=ro', uri=True)
for language, total, uploaded, active, size in db.execute('select language, count(*), sum(file_name is not null), sum(active = 1 and file_name is not null), coalesce(sum(size_bytes), 0) from videos group by language'):
    print(f'{language}: роликов {total}, с файлом {uploaded}, видны студентам {active}, {size / 2**30:.1f} ГБ')
PY"
