import subprocess
import time
import os
import re
import xml.etree.ElementTree as ET

DOCS_DIR = os.path.join(os.path.dirname(os.path.dirname(__file__)), "docs", "ui-timeline")
os.makedirs(DOCS_DIR, exist_ok=True)

CSV_PATH = os.path.join(DOCS_DIR, "uiautomator_timeline_raw.csv")
JSONL_PATH = os.path.join(DOCS_DIR, "bit_events.jsonl")
VIDEO_PATH = os.path.join(DOCS_DIR, "screenrecord_raw.mp4")

print(f"Target dir: {DOCS_DIR}")

def run_adb(cmd):
    return subprocess.run(f"adb {cmd}", shell=True, capture_output=True, text=True)

# 1. Clear logcat and previous dumps
run_adb("logcat -c")
run_adb("shell rm -f /sdcard/raw_capture.mp4 /sdcard/dump_*.xml")

# 2. Start screenrecord in background
print("Starting adb shell screenrecord (60s)...")
record_proc = subprocess.Popen("adb shell screenrecord /sdcard/raw_capture.mp4 --time-limit 60", shell=True)

start_time = time.time()
samples = []
frame_idx = 0

print("Polling UI hierarchy at ~4 Hz...")
with open(CSV_PATH, "w", encoding="utf-8") as f:
    f.write("t_ms,frame_idx,segment_id_or_text,y_top,y_bottom,x_left,x_right,viewport_bounds\n")

viewport_bounds = "[0,0][1224,2700]" # default fallback

try:
    while time.time() - start_time < 60:
        t_now_ms = int(time.time() * 1000)
        dump_res = run_adb("shell uiautomator dump /sdcard/live_dump.xml")
        pull_res = run_adb(f"pull /sdcard/live_dump.xml live_dump_{frame_idx}.xml")
        
        xml_file = f"live_dump_{frame_idx}.xml"
        if os.path.exists(xml_file):
            try:
                tree = ET.parse(xml_file)
                root = tree.getroot()
                
                # find scroll viewport
                for node in root.iter():
                    cls = node.attrib.get('class', '')
                    bounds = node.attrib.get('bounds', '')
                    if 'ScrollView' in cls or 'RecyclerView' in cls or ('ViewGroup' in cls and '2700' in bounds):
                        viewport_bounds = bounds
                
                with open(CSV_PATH, "a", encoding="utf-8") as f:
                    for node in root.iter():
                        text = node.attrib.get('text', '').strip()
                        desc = node.attrib.get('content-desc', '').strip()
                        bounds = node.attrib.get('bounds', '')
                        
                        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', bounds)
                        if not m:
                            continue
                        x1, y1, x2, y2 = map(int, m.groups())
                        
                        target_str = text if text else desc
                        if target_str and len(target_str) > 0:
                            # Clean text for CSV
                            clean_text = target_str.replace('"', '""').replace('\n', ' ')[:60]
                            f.write(f'{t_now_ms},{frame_idx},"{clean_text}",{y1},{y2},{x1},{x2},"{viewport_bounds}"\n')
            except Exception as e:
                print(f"Error parsing sample {frame_idx}: {e}")
            finally:
                if os.path.exists(xml_file):
                    os.remove(xml_file)
        
        frame_idx += 1
        elapsed = time.time() - start_time
        target_time = frame_idx * 0.25 # 4 Hz
        sleep_dur = target_time - elapsed
        if sleep_dur > 0:
            time.sleep(sleep_dur)
finally:
    record_proc.wait()
    print("Screenrecord finished. Pulling artifacts...")

run_adb(f"pull /sdcard/raw_capture.mp4 \"{VIDEO_PATH}\"")

# Pull event logcat
print("Collecting BIT_EVENT_BUS logcat...")
log_res = run_adb("logcat -d -s BIT_EVENT_BUS:I")
with open(JSONL_PATH, "w", encoding="utf-8") as f:
    for line in log_res.stdout.splitlines():
        if "{" in line and "}" in line:
            json_part = line[line.find("{"):line.rfind("}")+1]
            f.write(json_part + "\n")

# Also pull on-device bit_events.jsonl if present
run_adb(f"pull /sdcard/bit_events.jsonl \"{JSONL_PATH}.device.jsonl\"")

print(f"Capture complete. Raw artifacts saved to {DOCS_DIR}")
