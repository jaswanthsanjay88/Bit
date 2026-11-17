import xml.etree.ElementTree as ET
import re
from collections import Counter

tree = ET.parse('now.xml')
sentences = []
for node in tree.iter():
    t = node.attrib.get('text', '').strip()
    if t.startswith("I'll ") or t.startswith("I can "):
        first_sentence = re.split(r'[.!?\n]', t)[0].strip()
        norm = re.sub(r'[^a-z0-9 ]', '', first_sentence.lower())
        sentences.append((first_sentence, norm))

print(f"Total assistant introductory messages found: {len(sentences)}")
for idx, (orig, norm) in enumerate(sentences):
    print(f"  [{idx+1}] {orig}")

c = Counter(n for _, n in sentences)
print("\nRepetition Analysis:")
for norm, count in c.items():
    print(f"  Count = {count}: \"{norm}\"")

# Check normalized variants sharing the same intent:
# All sentences intend to "fix the python bugs in the backend and build/complete the frontend"
print("\nSemantically identical intros (fix backend bugs and build frontend):", len(sentences))
