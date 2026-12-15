"""Seed the dev app's database with the Tasks boards' sample tasks and a few Logbook entries.

Adds what is missing (matched by title); it never deletes. Same pull/push steps as seed_dev_habits.py:

    ADB=~/Library/Android/sdk/platform-tools/adb; APP=com.chiraglabs.sadhana.dev
    $ADB shell am force-stop $APP
    $ADB exec-out run-as $APP cat databases/sadhana.db > .captures/seed.db   # also back this up
    python3 -I scripts/seed_dev_tasks.py .captures/seed.db
    $ADB shell "run-as $APP sh -c 'cat > databases/sadhana.db && rm -f databases/sadhana.db-wal databases/sadhana.db-shm'" < .captures/seed.db

Dates are relative to today, so the list reads like the board on any day.
"""
import json
import sqlite3
import sys
from datetime import date, datetime, timedelta

ZONE = datetime.now().astimezone().tzinfo  # this computer's time zone
TODAY = datetime.now(ZONE).date()
DAYS = ["MO", "TU", "WE", "TH", "FR", "SA", "SU"]


def midnight(d: date) -> int:
    return int(datetime(d.year, d.month, d.day, tzinfo=ZONE).timestamp() * 1000)


def at(d: date, hour: int, minute: int = 0) -> int:
    return midnight(d) + (hour * 60 + minute) * 60_000


db = sqlite3.connect(sys.argv[1])
c = db.cursor()


def tag_id(name: str) -> int:
    c.execute("INSERT OR IGNORE INTO tags(name, normalizedName, colorKey, icon, createdAt) VALUES (?,?,NULL,NULL,?)",
              (name, name.lower(), midnight(TODAY - timedelta(days=60))))
    return c.execute("SELECT id FROM tags WHERE normalizedName=?", (name.lower(),)).fetchone()[0]


def checklist(items):
    return json.dumps([{"title": t, "done": d, "completedAt": midnight(TODAY) if d else None} for t, d in items])


def add(title, due=None, all_day=False, priority=1, pinned=False, notes="", tag=None, rule=None, after=None,
        remind=False, items=None, stage=0, done_at=None):
    if c.execute("SELECT 1 FROM tasks WHERE title=?", (title,)).fetchone():
        return None
    now = midnight(TODAY - timedelta(days=7))
    # Room v23 (Meru 0.2): a task with its reminder off starts Quiet.
    cols = [r[1] for r in c.execute("PRAGMA table_info(tasks)")]
    has_nudge = "nudge" in cols
    # Room v24 (Meru 0.6): lists that never close; seeded tasks are ordinary ones.
    has_never_ends = "neverEnds" in cols
    c.execute(
        "INSERT INTO tasks(title, notes, dueAt, allDay, priority, done, sortOrder, createdAt, updatedAt, completedAt,"
        " checklistJson, isPinned, reminderEnabled, stage, durationMinutes, recurrence, recurAfterDays"
        + (", nudge" if has_nudge else "") + (", neverEnds" if has_never_ends else "") + ")"
        " VALUES (?,?,?,?,?,?,0,?,?,?,?,?,?,?,NULL,?,?" + (",?" if has_nudge else "") + (",0" if has_never_ends else "") + ")",
        (title, notes, due, int(all_day), priority, int(done_at is not None), now, done_at or now, done_at,
         checklist(items) if items else "[]", int(pinned), int(remind), 3 if done_at else stage, rule, after)
        + ((1 if remind else 0,) if has_nudge else ()),
    )
    tid = c.lastrowid
    if tag:
        c.execute("INSERT OR IGNORE INTO task_tag_cross_ref(taskId, tagId) VALUES (?,?)", (tid, tag_id(tag)))
    if done_at:
        c.execute("INSERT OR IGNORE INTO task_completions(taskId, titleSnapshot, prioritySnapshot, completedAt, detailSnapshot)"
                  " VALUES (?,?,?,?,NULL)", (tid, title, priority, done_at))
    return tid


d = TODAY
add("Renew passport", at(d + timedelta(days=27), 0), all_day=True, priority=2, pinned=True, tag="Admin", stage=2,
    notes="Waiting on the photo studio")
add("Submit expense receipts", at(d - timedelta(days=4), 10), priority=2, tag="Admin", stage=1,
    notes="Cab and hotel from the conference trip")
add("Pay rent", at(d, 18), priority=2, tag="Home", remind=True, rule=f"FREQ=MONTHLY;BYMONTHDAY={d.day}",
    notes="Transfer to the landlord before 7")
add("Call mom", at(d, 19, 30), priority=1, remind=True, notes="Ask about the trip dates")
add("Grocery run", at(d, 0), all_day=True, priority=0, tag="Home", stage=1,
    items=[("Milk", True), ("Eggs", True), ("Bread", False), ("Spinach", False), ("Coffee beans", False)],
    notes="Big shop for the week. Cloth bags are by the door.")
add("Water the plants", at(d + timedelta(days=1), 0), all_day=True, priority=0, tag="Home", after=3)
sync_day = d + timedelta(days=2)
add("Team sync notes", at(sync_day, 0), all_day=True, priority=1, tag="Work",
    rule=f"FREQ=WEEKLY;BYDAY={DAYS[sync_day.weekday()]}")
add("Two medium problems", at(d + timedelta(days=3), 0), all_day=True, priority=1, tag="leetcode", stage=1)
add("Book the dentist", at(d + timedelta(days=8), 0), all_day=True, priority=0, tag="Health")
add("Learn sourdough", priority=0, tag="Home")
add("Pay electricity bill", at(d, 0), all_day=True, priority=0, tag="Home", rule=f"FREQ=MONTHLY;BYMONTHDAY={d.day}",
    done_at=at(d, 9, 12), notes="Check the current reading first")

# Logbook: things finished on earlier days whose tasks are gone.
if not c.execute("SELECT 1 FROM task_completions WHERE titleSnapshot='Reply to the landlord'").fetchone():
    y = d - timedelta(days=1)
    for title, when, detail in [
        ("Booked the cab", at(d, 8, 40), None),
        ("Grocery run (last week)", at(y, 19, 5), "5/5 · Milk, Eggs +3"),
        ("Two medium problems (Mon)", at(y, 16, 20), None),
        ("Reply to the landlord", at(y, 11, 2), None),
        ("Team sync notes (last week)", at(y, 10, 15), None),
        ("Weekend reset", at(d - timedelta(days=3), 12, 30), "5/5 · Laundry, Dishes +3"),
        ("Rent receipt for taxes", at(d - timedelta(days=33), 10), None),
        ("Parent-teacher meeting", at(d - timedelta(days=16), 17), None),
    ]:
        c.execute("INSERT INTO task_completions(taskId, titleSnapshot, prioritySnapshot, completedAt, detailSnapshot)"
                  " VALUES (NULL,?,1,?,?)", (title, when, detail))

db.commit()
print(c.execute("SELECT COUNT(*) FROM tasks").fetchone()[0], "tasks,",
      c.execute("SELECT COUNT(*) FROM task_completions").fetchone()[0], "completions")
