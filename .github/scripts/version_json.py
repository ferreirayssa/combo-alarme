"""Monta o version.json que o app lê em Configurações › Atualizações.

Uso: python version_json.py N REPO notas.md anteriores.json > version.json
- N: número desta versão (github.run_number) -> tag v1.0.N
- anteriores.json: saída de `gh api repos/REPO/releases` (pode estar vazio)
"""
import json
import sys
from datetime import datetime, timezone

n, repo, notes_path, prev_path = int(sys.argv[1]), sys.argv[2], sys.argv[3], sys.argv[4]
notes = open(notes_path, encoding="utf-8").read()
try:
    prev = json.load(open(prev_path, encoding="utf-8"))
except Exception:
    prev = []

cur = {"n": n, "name": f"Combo Alarme 1.0.{n}", "notes": notes,
       "date": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")}
releases = [cur]
for r in prev if isinstance(prev, list) else []:
    if r.get("draft") or r.get("prerelease"):
        continue
    try:
        rn = int(str(r.get("tag_name", "")).rsplit(".", 1)[-1].lstrip("v"))
    except ValueError:
        continue
    if rn == n:
        continue
    releases.append({"n": rn, "name": r.get("name") or r.get("tag_name"),
                     "notes": r.get("body") or "", "date": r.get("published_at") or ""})

json.dump({"latest": {**cur, "apk": f"https://github.com/{repo}/releases/download/v1.0.{n}/ComboAlarme.apk"},
           "releases": releases}, sys.stdout, ensure_ascii=False, indent=1)
