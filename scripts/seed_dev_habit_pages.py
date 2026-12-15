"""Top up the dev app's seeded habits so the three habit pages have what their boards show.

Run after seed_dev_habits.py, the same way (pull, run on the copy, push back):

    python3 -I scripts/seed_dev_habit_pages.py .captures/seed.db

- Journal: a tick time for every step on its kept days (last 30), the third
  step left undone on weekends, an alert on the third step, today untouched.
- Water: paced every 2 h from 8 am to 8 pm, each day's glasses as single +1
  events (mostly 7–11 am), today's three at 7:50, 8:30 and 9:10, and a −1
  correction yesterday.

Debug builds only. Written for Room v19.
"""
import json
import random
import sqlite3
import sys
from datetime import date, datetime, timedelta

ZONE = datetime.now().astimezone().tzinfo  # this computer's time zone
TODAY = datetime.now(ZONE).date()
CHECKIN = 2
random.seed(11)


def midnight(d: date) -> int:
    return int(datetime(d.year, d.month, d.day, tzinfo=ZONE).timestamp() * 1000)


def at(d: date, minute: int) -> int:
    return midnight(d) + minute * 60_000


db = sqlite3.connect(sys.argv[1])
c = db.cursor()

# ── Journal ──
jid, steps_json = c.execute("SELECT id, stepsJson FROM habits WHERE title='Journal' AND deleted=0").fetchone()
steps = json.loads(steps_json)
steps[2]["reminderMinutes"] = 7 * 60 + 10
for s in steps:
    s["done"] = False
    s.pop("lastDoneDay", None)
c.execute("UPDATE habits SET stepsJson=? WHERE id=?", (json.dumps(steps), jid))
c.execute("DELETE FROM effort_sessions WHERE habitId=? AND note LIKE 'Step: %'", (jid,))
c.execute("DELETE FROM habit_completions WHERE habitId=? AND day=?", (jid, midnight(TODAY)))
for back in range(30, 0, -1):
    d = TODAY - timedelta(days=back)
    if not c.execute("SELECT 1 FROM habit_completions WHERE habitId=? AND day=?", (jid, midnight(d))).fetchone():
        continue
    weekend = d.isoweekday() >= 6
    minute = 7 * 60 + random.randint(0, 9) + (70 if weekend and random.random() < 0.5 else 0)
    for i, s in enumerate(steps):
        if i == 2 and weekend:
            continue
        t = at(d, minute + i * 2)
        c.execute("INSERT INTO effort_sessions(habitId, habitTitle, habitIcon, day, startedAt, endedAt, minutes, source, note) VALUES (?,?,?,?,?,?,0,?,?)",
                  (jid, "Journal", "journaling", midnight(d), t, t, CHECKIN, "Step: " + s["title"]))
    if weekend:
        c.execute("DELETE FROM habit_completions WHERE habitId=? AND day=?", (jid, midnight(d)))

# ── Water ──
wid = c.execute("SELECT id FROM habits WHERE title='Water' AND deleted=0").fetchone()[0]
c.execute("UPDATE habits SET distributedReminderJson=? WHERE id=?",
          (json.dumps({"enabled": True, "startMinutes": 480, "endMinutes": 1200, "intervalMinutes": 120}), wid))
c.execute("DELETE FROM count_events WHERE habitId=?", (wid,))
for back in range(28, -1, -1):
    d = TODAY - timedelta(days=back)
    row = c.execute("SELECT value FROM habit_completions WHERE habitId=? AND day=?", (wid, midnight(d))).fetchone()
    if not row:
        continue
    if back == 0:
        times = [7 * 60 + 50, 8 * 60 + 30, 9 * 60 + 10]
    else:
        n = int(row[0])
        morning = max(1, round(n * 0.7))
        times = sorted([random.randint(7 * 60, 11 * 60) for _ in range(morning)] +
                       [random.randint(12 * 60, 21 * 60) for _ in range(n - morning)])
    for t in times:
        c.execute("INSERT INTO count_events(habitId, day, amount, source, sourceTaskId, note, createdAt) VALUES (?,?,1.0,0,NULL,'',?)",
                  (wid, midnight(d), at(d, t)))
y = TODAY - timedelta(days=1)
c.execute("INSERT INTO count_events(habitId, day, amount, source, sourceTaskId, note, createdAt) VALUES (?,?,1.0,0,NULL,'',?)", (wid, midnight(y), at(y, 21 * 60 + 38)))
c.execute("INSERT INTO count_events(habitId, day, amount, source, sourceTaskId, note, createdAt) VALUES (?,?,-1.0,2,NULL,'Double tap',?)", (wid, midnight(y), at(y, 21 * 60 + 40)))

db.commit()
print("journal step ticks:", c.execute("SELECT count(*) FROM effort_sessions WHERE habitId=? AND note LIKE 'Step: %'", (jid,)).fetchone()[0],
      "water events:", c.execute("SELECT count(*) FROM count_events WHERE habitId=?", (wid,)).fetchone()[0])
