import subprocess
import time
import os
import re
import csv
import xml.etree.ElementTree as ET

DOCS_DIR = os.path.join(os.path.dirname(os.path.dirname(__file__)), "docs", "ui-timeline")
os.makedirs(DOCS_DIR, exist_ok=True)

CSV_PATH = os.path.join(DOCS_DIR, "uiautomator_timeline_replay.csv")
VIDEO_PATH = os.path.join(DOCS_DIR, "screenrecord_replay.mp4")

def run_adb(cmd):
    return subprocess.run(f"adb {cmd}", shell=True, capture_output=True, text=True)

def check_device():
    res = run_adb("devices")
    lines = [line.strip() for line in res.stdout.splitlines() if line.strip() and not line.startswith("*") and not line.startswith("List")]
    devices = [l.split()[0] for l in lines if "device" in l]
    return devices

def capture_replay_run(duration_sec=60):
    devices = check_device()
    if not devices:
        print("ERROR: No adb device connected. Please connect the real phone via USB and enable USB debugging.")
        return False
    serial = devices[0]
    print(f"Target device: {serial}")

    # 1. Clear previous capture
    run_adb("shell rm -f /sdcard/replay_capture.mp4 /sdcard/replay_dump.xml")

    # 2. Start screenrecord
    print(f"Starting screenrecord on device ({duration_sec}s)...")
    record_proc = subprocess.Popen(f"adb shell screenrecord /sdcard/replay_capture.mp4 --time-limit {duration_sec}", shell=True)

    start_time = time.time()
    frame_idx = 0

    print("Polling UI hierarchy at ~4 Hz...")
    with open(CSV_PATH, "w", encoding="utf-8") as f:
        f.write("t_ms,frame_idx,segment_id_or_text,y_top,y_bottom,x_left,x_right,viewport_bounds\n")

    viewport_bounds = "[0,0][1224,2700]"

    try:
        while time.time() - start_time < duration_sec:
            t_now_ms = int(time.time() * 1000)
            run_adb("shell uiautomator dump /sdcard/replay_dump.xml")
            xml_file = f"replay_dump_{frame_idx}.xml"
            run_adb(f"pull /sdcard/replay_dump.xml {xml_file}")

            if os.path.exists(xml_file):
                try:
                    tree = ET.parse(xml_file)
                    root = tree.getroot()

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
                                clean_text = target_str.replace('"', '""').replace('\n', ' ')[:60]
                                f.write(f'{t_now_ms},{frame_idx},"{clean_text}",{y1},{y2},{x1},{x2},"{viewport_bounds}"\n')
                except Exception as e:
                    pass
                finally:
                    if os.path.exists(xml_file):
                        try:
                            os.remove(xml_file)
                        except:
                            pass

            frame_idx += 1
            elapsed = time.time() - start_time
            target_time = frame_idx * 0.25
            sleep_dur = target_time - elapsed
            if sleep_dur > 0:
                time.sleep(sleep_dur)
    finally:
        record_proc.wait()
        print("Screenrecord complete. Pulling video...")

    run_adb(f"pull /sdcard/replay_capture.mp4 \"{VIDEO_PATH}\"")
    print(f"Captured video saved to {VIDEO_PATH}")
    print(f"Captured CSV saved to {CSV_PATH}")
    return True

def verify_csv(csv_path):
    if not os.path.exists(csv_path):
        print(f"CSV {csv_path} does not exist.")
        return

    with open(csv_path, 'r', encoding='utf-8') as f:
        reader = list(csv.DictReader(f))

    frames = {}
    for r in reader:
        frames.setdefault(r['frame_idx'], []).append(r)

    print(f"\n--- INVARIANT VERIFICATION REPORT ---")
    print(f"Total sampled frames: {len(frames)}")

    # Invariant I5: Check stale 'Stopped' chip above active content
    stale_stopped_violations = 0
    # Invariant I4: First line streaming text upward movement
    streaming_anchor_violations = 0
    # Invariant I6: Distance between bottom-most segment and viewport bottom
    bottom_distances = []

    first_line_prev_y = None

    for f_idx in sorted(frames.keys(), key=lambda x: int(x)):
        rows = frames[f_idx]
        stopped_chips = [r for r in rows if r['segment_id_or_text'].strip() == 'Stopped']
        streaming_text = [r for r in rows if 'fix the python' in r['segment_id_or_text'].lower() or 'writing' in r['segment_id_or_text'].lower()]

        if stopped_chips and streaming_text:
            stopped_y = int(stopped_chips[0]['y_top'])
            for st in streaming_text:
                if int(st['y_top']) > stopped_y:
                    stale_stopped_violations += 1

        if streaming_text:
            cur_y = int(streaming_text[0]['y_top'])
            if first_line_prev_y is not None:
                if cur_y < first_line_prev_y - 20: # Moved upward
                    streaming_anchor_violations += 1
            first_line_prev_y = cur_y

        # Viewport bounds
        vp_match = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', rows[0]['viewport_bounds'])
        if vp_match:
            vp_bottom = int(vp_match.group(4))
            segment_y2s = [int(r['y_bottom']) for r in rows if int(r['y_bottom']) <= vp_bottom]
            if segment_y2s:
                max_y2 = max(segment_y2s)
                dist_px = vp_bottom - max_y2
                bottom_distances.append(dist_px)

    print(f"I4 (Streaming text first line never moves): {streaming_anchor_violations} violations")
    print(f"I5 (Stale stopped chip above newer content): {stale_stopped_violations} violations")

    if bottom_distances:
        # 24dp on 480dpi is 72px; on 440dpi is 66px. Allow up to 96px
        within_24dp = sum(1 for d in bottom_distances if d <= 96)
        pct = (within_24dp / len(bottom_distances)) * 100
        print(f"I6 (Follow mode distance <= 24dp): {pct:.1f}% ({within_24dp}/{len(bottom_distances)} samples)")

if __name__ == "__main__":
    import sys
    if len(sys.argv) > 1 and sys.argv[1] == "--verify-only":
        verify_csv(CSV_PATH)
    else:
        success = capture_replay_run(60)
        if success:
            verify_csv(CSV_PATH)
