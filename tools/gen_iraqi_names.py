"""Usage: python tools/gen_iraqi_names.py names.xlsx android/app/src/main/java/com/jaafer12/tarjoman/IraqiNames.kt
Makes IraqiNames.kt from the user's spreadsheet of names in use in Iraq: grouped by origin, duplicates and non-names removed."""
import openpyxl, sys
sys.stdout.reconfigure(encoding="utf-8")
SRC = sys.argv[1]; OUT = sys.argv[2]
# Not first names: a first name + father's name, a title, a city.
DROP = {"علي حسين", "علي كريم", "علي جاسم", "أمير المؤمنين", "نينوى", "عبد الهاشم"}
GROUPS = [("عربي متداول", "ARABIC", "Arabic"), ("ديني وإسلامي متداول", "RELIGIOUS", "religious"),
          ("كردي متداول", "KURDISH", "Kurdish"), ("تركماني متداول", "TURKMEN", "Turkmen"),
          ("مسيحي عراقي متداول", "CHRISTIAN", "Christian"), ("مسيحية عراقية متداولة", "CHRISTIAN", "Christian")]
rows = list(openpyxl.load_workbook(SRC, read_only=True, data_only=True)["كل الأسماء"].iter_rows(values_only=True))[1:]
by, seen = {}, set()
label = {k: l for _, k, l in GROUPS}
for sex, cat, name, _ in rows:
    name = " ".join(str(name).split())
    key = next(k for c, k, _ in GROUPS if c == cat)
    if name in DROP or name in seen: continue
    seen.add(name); by.setdefault(key, []).append(name)

def kstr(names, per=14):
    lines = ["، ".join(names[i:i + per]) for i in range(0, len(names), per)]
    return " +\n".join(f'        "{l}' + ("، " if j < len(lines) - 1 else "") + '"' for j, l in enumerate(lines))

# Common in Iraq but missing from the spreadsheet (عصام is the one the user saw misheard).
EXTRA = ["عصام", "كرار", "حسنين", "ضرغام", "مقتدى", "سرمد", "نصير", "فراس", "رياض", "صلاح", "رسول", "إحسان", "ثائر",
         "ستار", "جبار", "ناجي", "مؤيد", "حمودي", "علاوي", "أسد", "أنمار"]
by["MORE"] = [n for n in EXTRA if n not in seen]; seen.update(EXTRA)
label["MORE"] = "common in Iraq, missing from the spreadsheet"
order = ["ARABIC", "MORE", "RELIGIOUS", "KURDISH", "TURKMEN", "CHRISTIAN"]
out = ['package com.jaafer12.tarjoman', '',
       '/**',
       ' * First names in use in Iraq (' + str(len(seen)) + ': the list the user gave, plus a few common ones it lacked; men and women together, grouped by origin).',
       ' * Offered as suggestions while the traveller types their important names (see [NameSuggest]), so each is',
       ' * spelled right. Not given to the hearing models: tested, the whole list made them write names into',
       ' * ordinary words (حجزت باسم → هذا الزيت باسم), while a short list of the names the traveller saved helps.',
       ' * Made by tools/gen_iraqi_names.py from the spreadsheet: change the list there, not by hand.',
       ' */', 'object IraqiNames {']
for k in order:
    out.append(f'    /** {label[k]} ({len(by[k])}) */')
    out.append(f'    const val {k} =\n' + kstr(by[k]))
    out.append('')
out.append('    /** Every name once, in the order above (Arabic first: the most used). */')
out.append('    val ALL: List<String> by lazy { listOf(' + ', '.join(order) + ').flatMap { it.split("، ") } }')
out.append('}')
open(OUT, "w", encoding="utf-8", newline="\n").write("\n".join(out) + "\n")
print({k: len(v) for k, v in by.items()}, "total", len(seen))
