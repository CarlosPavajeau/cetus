"""Writes the DIAN annex code lists, modules/domain/src/main/java/com/cantte/cetus/domain/dian/DianCodeTables.java.

Source: the "Tablas Referenciadas" spreadsheets of the DIAN toolbox (Caja de herramientas FE V19, v2026, annex 1.9),
pinned by SHA-256 below. A new toolbox fails the hash check: review the differences, then update SOURCES.

    mise run dian-code-lists -- "<toolbox>/Anexo Tecnico/Tablas Referenciadas" && mise run fmt

The spreadsheets need two repairs:
- Excel stores numeric codes as numbers and drops their leading zeros: units go back to 2 digits, municipalities to 5
  and departments to 2.
- The unit table went through an automatic translation that turned some UN/ECE Rec 20 codes into Spanish words or
  reordered letters ("AS" became "COMO", "MON" became "LUN", "NMI" became "MNI"). UNIT_REPAIRS maps each one back to
  its Rec 20 code, matched by the row's description.
"""

import hashlib
import pathlib
import re
import sys

import openpyxl

SOURCES = {
    "units": (
        "13.3.6 Unidades de Cantidad @unitCode.xlsx",
        "64600b5f43e79b80e41f1b23f2f906e316b47e2aa8325a24f0fcbfc962656770",
    ),
    "means": (
        "13.3.4.2 Medios de Pago PaymentMeansCode.xlsx",
        "c085486ff9b939d97e72276a4323126f8c462f74f6f7b3aca1ea3fc1b9f291e1",
    ),
    "departments": (
        "13.4.2 Departamentos ISO 3166-2CO CountrySubentity, CountrySubentityCode.xlsx",
        "87b665bf5c727e6d5ef461ef98a6ced36702d861184c5421f3401ef63159eabf",
    ),
    "municipalities": (
        "13.4.3 Municipios-CityName.xlsx",
        "8ec83735c37dd89f45b1797f3e75c721683bac85038aa08569c5b61f98314e3b",
    ),
}

# Spreadsheet value -> UN/ECE Rec 20 code, with the row's description as evidence.
UNIT_REPAIRS = {
    "1ª": "1A",  # milla de coche (car mile)
    "2ª": "2A",  # radianes por segundo (radian per second)
    "4ª": "4A",  # Bobina (bobbin)
    "4º": "4O",  # Microfarad
    "5ª": "5A",  # barril por minuto (barrel per minute)
    "4": "06",  # spray pequeño (small spray)
    "ANA": "ANN",  # Año (year)
    "CE": "EC",  # cada uno por mes (each per month)
    "COMO": "AS",  # Surtido (assortment)
    "EN": "ON",  # onza por yarda cuadrada (ounce per square yard)
    "G K": "GK",  # gramo por kilogramo (gram per kilogram)
    "ITS": "STI",  # piedra, Reino Unido (stone UK)
    "LUN": "MON",  # mes (month)
    "MG": "MGM",  # miligramo (milligram)
    "MNI": "NMI",  # milla náutica (nautical mile)
    "OCS": "SCO",  # Puntuación (score)
    "Pi": "PI",  # tono (pitch)
    "SER": "BE",  # Haz (bundle)
    "SON": "ARE",  # Son (are)
    "SÍ": "AY",  # Montaje (assembly)
    "TNP": "NPT",  # número de partes (number of parts)
    "ÉL": "HE",  # centésima de quilate (hundredth of a carat)
}

CODE = re.compile(r"[0-9A-Z]{1,3}")
OUTPUT = pathlib.Path(__file__).parent.parent / "modules/domain/src/main/java/com/cantte/cetus/domain/dian/DianCodeTables.java"


def rows(folder, name):
    file, expected = SOURCES[name]
    path = folder / file
    actual = hashlib.sha256(path.read_bytes()).hexdigest()
    if actual != expected:
        sys.exit(f"{file} changed (sha256 {actual}); review it and update SOURCES")
    sheet = openpyxl.load_workbook(path, read_only=True, data_only=True).worksheets[0]
    return list(sheet.iter_rows(values_only=True))


def text(value, width=0):
    code = str(int(value)) if isinstance(value, float) and value.is_integer() else str(value).strip()
    return code.zfill(width) if width and code.isdigit() else code


def cells(table, columns):
    for row in table[1:]:
        for column in columns:
            if column < len(row) and row[column] not in (None, "Código"):
                yield row, column


def main(folder):
    units = set()
    for row, column in cells(rows(folder, "units"), (1, 3, 5)):
        raw = text(row[column])
        units.add(UNIT_REPAIRS.get(raw) or text(row[column], 2))
    means = {text(row[column]) for row, column in cells(rows(folder, "means"), (1, 3))}
    departments = {text(row[column], 2) for row, column in cells(rows(folder, "departments"), (1, 4))}
    municipalities = set()
    for row in rows(folder, "municipalities")[1:]:
        for column in (3, 7):
            if column < len(row) and row[column] is not None and str(row[column]).strip().isdigit():
                municipalities.add(text(row[column], 5))

    for name, codes in (("unit", units), ("payment means", means)):
        malformed = sorted(code for code in codes if not CODE.fullmatch(code))
        if malformed:
            sys.exit(f"Malformed {name} codes {malformed}: add them to the repairs")
    orphans = sorted(code for code in municipalities if code[:2] not in departments)
    if orphans:
        sys.exit(f"Municipalities without a department: {orphans}")

    OUTPUT.write_text(java(units, means, departments, municipalities), encoding="utf-8")
    print(f"{OUTPUT}: {len(units)} units, {len(means)} payment means, {len(departments)} departments, "
          f"{len(municipalities)} municipalities")


def constant(name, doc, codes, per_line):
    values = sorted(codes)
    lines = [", ".join(f'"{code}"' for code in values[i : i + per_line]) for i in range(0, len(values), per_line)]
    body = ",\n            ".join(lines)
    return f"    /** {doc} */\n    static final Set<String> {name} = Set.of(\n            {body});\n"


def java(units, means, departments, municipalities):
    return f"""package com.cantte.cetus.domain.dian;

import java.util.Set;

/** Generated by scripts/dian-code-lists.py from the DIAN annex spreadsheets; do not edit. See {{@link DianCodeLists}}. */
final class DianCodeTables {{

    private DianCodeTables() {{}}

{constant("UNITS", "Table 13.3.6, units of quantity ({@code @unitCode}).", units, 12)}
{constant("PAYMENT_MEANS", "Table 13.3.4.2, payment means ({@code PaymentMeansCode}).", means, 16)}
{constant("DEPARTMENTS", "Table 13.4.2, departments ({@code CountrySubentityCode}).", departments, 16)}
{constant("MUNICIPALITIES", "Table 13.4.3, municipalities; the first two digits are the department.", municipalities, 12)}}}
"""


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
