#!/usr/bin/env python3
"""Copies the macOS site presets (App/Services.swift SitePresets.all + Engine/RussianWhitelist.swift) to the Android
app as android/app/src/main/assets/presets.json, so both apps offer the same groups. Run after changing either list."""
import json, re, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
svc = (root / "App/Services.swift").read_text()
wl = (root / "Engine/RussianWhitelist.swift").read_text()

def strings(block):  # string literals outside // comments
    out = []
    for line in block.splitlines():
        line = re.sub(r'//.*$', '', line)
        out += re.findall(r'"((?:[^"\\]|\\.)*)"', line)
    return out

def puny(d):
    return ".".join(p if p.isascii() else "xn--" + p.encode("punycode").decode() for p in d.split("."))

group = re.search(r'static let groupName = "([^"]+)"', wl).group(1)
cats = wl[wl.index("static let categories"):wl.index("static var domains")]
seen, white = set(), []
for d in strings(cats)[0:]:
    if "." in d and " " not in d and d not in seen: seen.add(d); white.append(d)

body = svc[svc.index("enum SitePresets"):]
body = body[body.index("static let all"):body.index("static let direct")]
presets = []
for m in re.finditer(r'\(\s*"([^"]+)"\s*,\s*\[(.*?)\]\s*\)', body, re.S):
    presets.append({"name": m.group(1), "domains": [puny(d) for d in strings(m.group(2))]})
presets.append({"name": group, "domains": [puny(d) for d in white], "direct": True})
out = root / "android/app/src/main/assets/presets.json"
out.write_text(json.dumps(presets, ensure_ascii=False, indent=1) + "\n")
print(f"{len(presets)} presets, whitelist {len(white)} domains -> {out.relative_to(root)}")
