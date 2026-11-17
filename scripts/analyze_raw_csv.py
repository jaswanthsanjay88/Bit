import csv

with open('docs/ui-timeline/uiautomator_timeline_raw.csv', 'r', encoding='utf-8') as f:
    reader = csv.DictReader(f)
    rows = list(reader)

print(f"Total CSV samples: {len(rows)}")
timestamps = sorted(list(set(r['t_ms'] for r in rows)), key=lambda x: int(x))
print(f"Distinct dump timestamps ({len(timestamps)}): {timestamps[:3]} ... {timestamps[-3:]}")

frames = {}
for r in rows:
    frames.setdefault(r['t_ms'], []).append(r)

for t in sorted(frames.keys(), key=lambda x: int(x))[:5]:
    f_rows = frames[t]
    print(f"\n=== Frame at t={t} ===")
    for r in f_rows:
        txt = r['segment_id_or_text'].strip()
        if any(w in txt.lower() for w in ['stopped', 'resumed', 'running', 'inspecting', 'fix the python', 'jump to latest', 'copy', 'speak', 'thinking', 'cat >']):
            print(f"  y=[{r['y_top']},{r['y_bottom']}] x=[{r['x_left']},{r['x_right']}] text={txt[:60]}")
