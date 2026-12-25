#!/usr/bin/env python3
"""Builds Voyager's sticker pack in assets/stickers from two MIT-licensed npm packages.

  npm pack @lobehub/fluent-emoji-3d emoji-datasource
  tar -xzf lobehub-fluent-emoji-3d-*.tgz -C f3d && tar -xzf emoji-datasource-*.tgz -C ds
  python3 tools/make_stickers.py f3d/package ds/package

Pictures: Microsoft Fluent Emoji, 3D style (MIT), as packaged by LobeHub.
Names, categories and search words: emoji-datasource by iamcal (MIT).
Skin-tone variants are left out; each sticker keeps its default look.
"""
import json, os, shutil, sys

pictures, data = sys.argv[1], sys.argv[2]
out = os.path.join(os.path.dirname(__file__), '..', 'assets', 'stickers')
os.makedirs(out, exist_ok=True)
have = {f[:-5] for f in os.listdir(os.path.join(pictures, 'assets')) if f.endswith('.webp')}
order = ['Smileys & Emotion', 'People & Body', 'Animals & Nature', 'Food & Drink', 'Activities',
         'Travel & Places', 'Objects', 'Symbols', 'Flags']
groups = {c: [] for c in order}
for e in sorted(json.load(open(os.path.join(data, 'emoji.json'))), key=lambda e: e['sort_order']):
    if e['category'] not in groups:
        continue
    u = e['unified'].lower()
    code = next((c for c in (u, u.replace('-fe0f', '')) if c in have), None)
    if code is None:
        continue
    shutil.copyfile(os.path.join(pictures, 'assets', code + '.webp'), os.path.join(out, code + '.webp'))
    name = (e.get('name') or e['short_name']).capitalize()
    words = ' '.join(sorted(set(w.replace('_', ' ') for w in e['short_names'])))
    groups[e['category']].append({'c': code, 'n': name, 'k': words})
index = [{'name': c.replace('Smileys & Emotion', 'Smileys'), 'items': groups[c]} for c in order if groups[c]]
json.dump({'source': 'Microsoft Fluent Emoji 3D (MIT), names from emoji-datasource (MIT)', 'groups': index},
          open(os.path.join(out, 'index.json'), 'w'), separators=(',', ':'))
print(sum(len(g['items']) for g in index), 'stickers')
