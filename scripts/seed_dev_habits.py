"""Seed the dev app's database with the Habits board's sample habits and ~6 weeks of history.

Adds to what is there; it never deletes. Run it on a pulled copy, then push it back:

    ADB=~/Library/Android/sdk/platform-tools/adb; APP=com.chiraglabs.sadhana.dev
    $ADB shell am force-stop $APP
    $ADB exec-out run-as $APP cat databases/sadhana.db > .captures/seed.db   # also back this up
    python3 -I scripts/seed_dev_habits.py .captures/seed.db
    $ADB shell "run-as $APP sh -c 'cat > databases/sadhana.db && rm -f databases/sadhana.db-wal databases/sadhana.db-shm'" < .captures/seed.db

Debug builds only (run-as needs a debuggable app). Written for Room v19; works on a fresh v20 install too.
"""
import json
import random
import sqlite3
import sys
from datetime import date, datetime, timedelta

ZONE = datetime.now().astimezone().tzinfo  # this computer's time zone
TODAY = datetime.now(ZONE).date()
random.seed(7)


def midnight(d: date) -> int:
    return int(datetime(d.year, d.month, d.day, tzinfo=ZONE).timestamp() * 1000)


def at(d: date, minute: int) -> int:
    return midnight(d) + minute * 60_000


db = sqlite3.connect(sys.argv[1])
c = db.cursor()

# Tags (null colour = picked from the name).
tags = {}
for name in ["Mind", "Morning", "Health", "Work", "Quiet", "leetcode", "hydration", "Home", "Admin"]:
    c.execute("INSERT OR IGNORE INTO tags(name, normalizedName, colorKey, icon, createdAt) VALUES (?,?,NULL,NULL,?)",
              (name, name.lower(), midnight(TODAY - timedelta(days=60))))
    tags[name] = c.execute("SELECT id FROM tags WHERE normalizedName=?", (name.lower(),)).fetchone()[0]

# Two tasks so Home and Admin are task-only tags.
for title, tag in [("Fix the tap", "Home"), ("File expenses", "Admin")]:
    cols = [r[1] for r in c.execute("PRAGMA table_info(tasks)")]
    notnull = {r[1]: (r[2], r[3], r[4]) for r in c.execute("PRAGMA table_info(tasks)")}
    vals = {}
    for col in cols:
        typ, nn, default = notnull[col]
        if col == "id" or default is not None or not nn:
            continue
        vals[col] = 0 if typ == "INTEGER" or typ == "REAL" else ""
    vals["title"] = title
    vals["checklistJson"] = "[]"
    if "createdAt" in vals:
        vals["createdAt"] = midnight(TODAY)
    c.execute(f"INSERT INTO tasks({','.join(vals)}) VALUES ({','.join('?' * len(vals))})", list(vals.values()))
    c.execute("INSERT INTO task_tag_cross_ref(taskId, tagId) VALUES (?,?)", (c.lastrowid, tags[tag]))

MOMENT, CLOCK, AFTER, ANYTIME = 0, 1, 2, 3
DONE, COUNT, MINUTES = 0, 1, 2
DAILY, WEEKDAYS, WEEKLY = 0, 1, 2
created = TODAY - timedelta(days=45)


def habit(title, icon, color, mode, target, unit, plan, freq=DAILY, weekdays="1,2,3,4,5,6,7", times_week=3,
          steps=(), tag_names=(), moment=None, after=None, minute=None, paused=None, resume=None, deleted=0,
          accumulating=False, linked=None, category="Mind"):
    steps_json = json.dumps([{"title": s, "done": False} for s in steps]) if steps else "[]"
    # Room v23 (Meru 0.2) adds how Meru nudges each habit; seeded habits are Normal.
    nudge_col, nudge_val = (", nudge", ",1") if "nudge" in [r[1] for r in c.execute("PRAGMA table_info(habits)")] else ("", "")
    c.execute(
        f"""INSERT INTO habits(title, icon, frequencyMode, weekdays, timesPerWeek, timesPerMonth, intervalDays,
           trackingMode, target, unit, reminderMinutes, createdAt, deleted, colorKey, stepsJson, pausedAt, sortOrder,
           category, countBehavior, unitLabel, linkedTagId, distributedReminderJson, planKind, momentId, afterHabitId,
           planMinute, windowMinutes, minimumAmount, why, resumeAt{nudge_col})
           VALUES (?,?,?,?,?,?,?,?,?,?,NULL,?,?,?,?,?,0,?,?,NULL,?,NULL,?,?,?,?,40,0,'',?{nudge_val})""",
        (title, icon, freq, weekdays, times_week, 10, 2, mode, target, unit, at(created, 600), deleted, color,
         steps_json, paused, category, 1 if accumulating else 0, linked, plan, moment, after, minute, resume))
    hid = c.lastrowid
    c.execute("INSERT INTO habit_plan_versions(habitId, fromDay, planKind, momentId, afterHabitId, planMinute, windowMinutes) VALUES (?,?,?,?,?,?,40)",
              (hid, midnight(created), plan, moment, after, minute))
    for t in tag_names:
        c.execute("INSERT INTO habit_tag_cross_ref(habitId, tagId) VALUES (?,?)", (hid, tags[t]))
    return hid


def history(hid, title, icon, mode, target, rate, start_minute, days=45, skip_today=True, only=None):
    for back in range(days, -1 if not skip_today else 0, -1):
        d = TODAY - timedelta(days=back)
        if only and d.isoweekday() not in only:
            continue
        if random.random() > rate:
            continue
        value = target if mode != DONE else 1.0
        if mode == MINUTES:
            value = float(random.choice([target, target, target, target * 0.6, target * 1.3]))
            value = round(value)
            start = at(d, start_minute + random.randint(-10, 35))
            c.execute("INSERT INTO effort_sessions(habitId, habitTitle, habitIcon, day, startedAt, endedAt, minutes, source, note, loggedLater) VALUES (?,?,?,?,?,?,?,0,'',0)",
                      (hid, title, icon, midnight(d), start, start + int(value * 60_000), value))
        elif mode == COUNT:
            value = float(max(1, round(target * random.choice([1, 1, 0.75, 1.1]))))
        c.execute("INSERT INTO habit_completions(habitId, day, value, createdAt, loggedLater) VALUES (?,?,?,?,0)",
                  (hid, midnight(d), value, at(d, start_minute + 20)))


med = habit("Meditate", "meditation", "indigo", MINUTES, 20, "min", MOMENT, moment=2, minute=0, tag_names=["Mind", "Morning"])
history(med, "Meditate", "meditation", MINUTES, 20, 0.85, 390)
# Meditate done today.
c.execute("INSERT INTO habit_completions(habitId, day, value, createdAt, loggedLater) VALUES (?,?,?,?,0)", (med, midnight(TODAY), 20.0, at(TODAY, 400)))
jour = habit("Journal", "journaling", "lavender", DONE, 1, "", AFTER, after=med, steps=["Three lines on yesterday", "One thing I'm grateful for", "Today's one thing"], tag_names=["Mind", "Morning"])
history(jour, "Journal", "journaling", DONE, 1, 0.7, 410)
stretch = habit("Stretch", "wellness", "moss", MINUTES, 10, "min", MOMENT, freq=WEEKDAYS, weekdays="1,2,3,4,5", moment=3, minute=-30, tag_names=["Morning", "Health"], category="Health")
history(stretch, "Stretch", "wellness", MINUTES, 10, 0.65, 450, only={1, 2, 3, 4, 5})
deep = habit("Deep work", "work", "blue", MINUTES, 50, "min", CLOCK, freq=WEEKDAYS, weekdays="1,2,3,4,5", minute=570, tag_names=["Work"], category="Work")
history(deep, "Deep work", "work", MINUTES, 50, 0.78, 570, only={1, 2, 3, 4, 5})
read = habit("Read", "reading", "amber", COUNT, 20, "pages", MOMENT, moment=4, minute=0, tag_names=["Quiet"], category="Learning")
history(read, "Read", "reading", COUNT, 20, 0.5, 780)
water = habit("Water", "hydration", "ocean", COUNT, 8, "glasses", ANYTIME, tag_names=["Health", "hydration"], category="Health")
history(water, "Water", "hydration", COUNT, 8, 0.8, 600)
c.execute("INSERT INTO habit_completions(habitId, day, value, createdAt, loggedLater) VALUES (?,?,?,?,0)", (water, midnight(TODAY), 3.0, at(TODAY, 660)))
sunset = habit("Digital sunset", "digital_detox", "slate", DONE, 1, "", MOMENT, moment=7, minute=-60, tag_names=["Mind", "Quiet"])
history(sunset, "Digital sunset", "digital_detox", DONE, 1, 0.6, 1290)
run = habit("Long run", "running", "coral", DONE, 1, "", ANYTIME, freq=WEEKLY, times_week=3, tag_names=["Health"], category="Health")
history(run, "Long run", "running", DONE, 1, 0.4, 420)
code = habit("Problems solved", "programming", "ocean", COUNT, 1, "problems", ANYTIME, accumulating=True, linked=tags["leetcode"], category="Learning")
for back in range(45, 0, -1):
    d = TODAY - timedelta(days=back)
    if random.random() < 0.55:
        c.execute("INSERT INTO count_events(habitId, day, amount, source, sourceTaskId, note, createdAt) VALUES (?,?,?,0,NULL,'',?)",
                  (code, midnight(d), float(random.randint(1, 3)), at(d, 1200)))

lang = habit("Language practice", "learning", "indigo", MINUTES, 15, "min", ANYTIME, tag_names=["Mind"],
             paused=at(date(2026, 9, 28), 600), resume=midnight(TODAY + timedelta(days=7)))
history(lang, "Language practice", "learning", MINUTES, 15, 0.6, 1000, days=45)
sketch = habit("Daily sketch", "art", "lavender", MINUTES, 15, "min", ANYTIME, tag_names=["Quiet"], paused=at(date(2026, 8, 30), 600))
habit("Cold shower", "wellness", "blue", DONE, 1, "", ANYTIME, tag_names=["Health", "Morning"], deleted=1)
habit("No sugar", "nutrition", "coral", DONE, 1, "", ANYTIME, tag_names=["Health"], deleted=1)

db.commit()
print("habits:", c.execute("SELECT count(*) FROM habits").fetchone()[0],
      "completions:", c.execute("SELECT count(*) FROM habit_completions").fetchone()[0])
