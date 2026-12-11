# -*- coding: utf-8 -*-
"""
냥코 게임 데이터 → 앱용 DB (app/src/main/assets/nyanko_db.json)

데이터 출처: https://github.com/fieryhenry/BCData (한국판 14.7.0kr)
사용: python tools/build_db.py <BCData/14.7.0kr 경로>

칸 위치는 설명문·이름과 대조해서 확인함:
  적(t_unit.csv, 행 = 스테이지 적 ID): 0 체력, 3 공격력, 5 사거리,
     10 빨간, 13 떠있는, 14 검은, 15 메탈, 16 무속성, 17 천사, 18 에일리언, 19 좀비, 72 고대, 93 악마
  캐릭터(unitNNN.csv, 행 = 형태): 0 체력, 3 공격력, 4 공격 간격, 5 사거리, 6 비용(×1.5 = 실제), 7 재생산,
     대상: 10 빨간, 16 떠있는, 17 검은, 18 메탈, 19 무속성, 20 천사, 21 에일리언, 22 좀비, 78 고대, 96 악마
     능력: 23 엄청 강하다, 24 넉백, 25 멈춤, 27 느리게, 29 맷집, 30 초데미지
"""
import csv, json, os, re, sys

ROOT = sys.argv[1] if len(sys.argv) > 1 else "BCData/14.7.0kr"
D, R = os.path.join(ROOT, "DataLocal"), os.path.join(ROOT, "resLocal")
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "nyanko_db.json")

TRAITS = ["red", "float", "black", "metal", "white", "angel", "alien", "zombie", "relic", "aku"]
E_COL = {"red": 10, "float": 13, "black": 14, "metal": 15, "white": 16, "angel": 17, "alien": 18, "zombie": 19, "relic": 72, "aku": 93}
C_COL = {"red": 10, "float": 16, "black": 17, "metal": 18, "white": 19, "angel": 20, "alien": 21, "zombie": 22, "relic": 78, "aku": 96}
ABIL = {"strong": 23, "kb": 24, "freeze": 25, "slow": 27, "resist": 29, "massive": 30}


def num(r, c):
    try:
        return int(r[c])
    except (IndexError, ValueError):
        return 0


def rows_of(path):
    out = []
    for r in csv.reader(open(path, encoding="utf-8")):
        if r and r[0].strip().lstrip("-").isdigit():
            out.append([x.split("//")[0].strip() for x in r])
    return out


# ── 적 ──
names = [l.rstrip("\n").split("\t")[0] for l in open(os.path.join(R, "Enemyname.tsv"), encoding="utf-8")]
t_unit = list(csv.reader(open(os.path.join(D, "t_unit.csv"), encoding="utf-8")))
enemies = {}
for sid in range(2, len(t_unit)):
    r = t_unit[sid]
    if num(r, 0) <= 0:
        continue
    name = names[sid - 2] if sid - 2 < len(names) else ""
    if not name or name == "ダミー":
        continue
    enemies[sid] = {"n": name, "hp": num(r, 0), "atk": num(r, 3), "rng": num(r, 5),
                    "t": [t for t in TRAITS if num(r, E_COL[t]) == 1]}

# ── 스테이지 ──
stages = []
for f in sorted(os.listdir(R)):
    m = re.match(r"StageName_R([A-Z]+)_ko\.csv$", f)
    if not m:
        continue
    typ = m.group(1)
    for mi, line in enumerate(open(os.path.join(R, f), encoding="utf-8")):
        for si, sname in enumerate(line.rstrip("\n").split("|")):
            sname = sname.strip()
            if not sname or sname == "＠":
                continue
            p = os.path.join(D, f"stageR{typ}{mi:03d}_{si:02d}.csv")
            if not os.path.exists(p):
                continue
            rs = rows_of(p)
            if len(rs) < 3:
                continue
            castle = rs[1] if len(rs[0]) <= 7 else rs[0]
            body = rs[2:] if len(rs[0]) <= 7 else rs[1:]
            ens = []
            for r in body:
                eid = num(r, 0)
                if eid < 2 or eid not in enemies:
                    continue
                boss = num(r, 8) >= 1
                mag = num(r, 9) or 100
                if not any(e["id"] == eid for e in ens):
                    ens.append({"id": eid, "boss": boss, "mag": mag})
            if ens:
                stages.append({"type": typ, "map": mi, "no": si, "n": sname, "hp": num(castle, 1), "e": ens})

# ── 캐릭터 ──
cats = []
for f in sorted(os.listdir(D)):
    m = re.match(r"unit(\d{3})\.csv$", f)
    if not m:
        continue
    cid = int(m.group(1)) - 1
    rs = rows_of(os.path.join(D, f))
    p = os.path.join(R, f"Unit_Explanation{cid + 1}_ko.csv")
    nm = [l.split("|")[0].strip() for l in open(p, encoding="utf-8")] if os.path.exists(p) else []
    forms = []
    for fi, r in enumerate(rs[:4]):
        n = nm[fi] if fi < len(nm) else ""
        # 이름이 '730_1' 같은 미완성 데이터, 비용 0은 제외
        if not n or num(r, 0) <= 0 or num(r, 6) <= 0 or re.fullmatch(r"\d+_\d+", n):
            continue
        forms.append({
            "n": n, "hp": num(r, 0), "atk": num(r, 3), "tba": num(r, 4), "rng": num(r, 5), "cost": num(r, 6) * 3 // 2,
            "cd": num(r, 7),
            "t": [t for t in TRAITS if num(r, C_COL[t]) == 1],
            "a": [a for a, c in ABIL.items() if num(r, c) > 0],
        })
    if forms:
        cats.append({"id": cid, "f": forms})

db = {"src": "BCData 14.7.0kr (github.com/fieryhenry/BCData)", "enemies": enemies, "stages": stages, "cats": cats}
os.makedirs(os.path.dirname(OUT), exist_ok=True)
json.dump(db, open(OUT, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
print(f"적 {len(enemies)} · 스테이지 {len(stages)} · 캐릭터 {len(cats)} → {OUT} ({os.path.getsize(OUT)//1024} KB)")
