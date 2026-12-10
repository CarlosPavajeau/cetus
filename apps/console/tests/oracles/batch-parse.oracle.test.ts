import { differs, oracleProperty, pass, violation, type Observation } from "@tanstack/oracles";
/**
 * This oracle owns what a batch file becomes: the invoice that `parseTable` and `parseCsv` hand to
 * `/v1/invoice-batches`, or the cell they blame, for the municipality, quantity and price cells, the invoice
 * columns repeated on later rows, and the CSV form of a sheet. It owns `src/features/batches/parse.ts`'s
 * `parseTable` and `parseCsv`.
 *
 * ```ts
 * parseCsv("…;5001;…")                        // → Medellín (05001), as Excel's number cell 5001
 * parseTable([… Precio: "12345678901.123456" …]) // → unitPrice 12345678901.123456, every digit kept
 * parseTable([… Cantidad: 1.1234567 …])          // → refused at Cantidad, as the text "1.1234567"
 * parseTable([row 2 "NIT", row 3 "nit"])         // → one invoice: the later row repeats the value
 * parseCsv(sheet written as CSV)                 // → what parseTable(sheet) gives
 * ```
 *
 * Saving a spreadsheet as CSV drops the leading zero of every DANE code in Antioquia (05) and Atlántico (08):
 * Excel's number cell 5001 and the CSV's text "5001" name the same municipality, and a reader that pads only
 * the number turns away 148 of the country's 1,122.
 *
 * Three things make the cells hard to read. The cell kind: Excel hands over numbers, dates and text, a CSV only
 * text, and the same value must read the same either way. The JavaScript number: it keeps about 16 significant
 * digits, while the API takes up to 14 integer digits and 6 decimals as a `BigDecimal`. The first row: the
 * invoice columns live there, and a later row of the same reference may leave them empty or repeat them.
 *
 * Municipality. For every municipality of the DIVIPOLA, its DANE code (a number or text, with or without its
 * leading zeros) or its label as the template lists it ("Montería - Córdoba", in any case, with or without
 * accents) gives that municipality's address. Decision by Carlos Pavajeau (GitHub CarlosPavajeau), 2026-12-10;
 * the error message asks for "su código DANE" (`parse.ts`, `municipalityOf`).
 *
 * Exact decimal. For every quantity or unit price written with 1 to 14 integer digits and up to 6 decimals,
 * with a comma or a dot, in a text or a number cell, the invoice carries exactly that decimal; more decimals,
 * more integer digits, thousands separators, a minus sign, or a quantity of zero are refused at that cell. A
 * number cell is read as the decimal Excel shows for it (its shortest form), never rounded. Decision by Carlos
 * Pavajeau (GitHub CarlosPavajeau), 2026-12-10, with `@Digits(integer = 14, fraction = 6)` on `BigDecimal` in
 * the API's `InvoiceRequest`.
 *
 * Repeated value. For every invoice column, a later row of the same reference that is empty, or whose cell
 * reads as the same value as the first row's (another case, a label for its code, a number for its text, a
 * date in another format), is accepted; a cell that reads as another value is refused at that row and column.
 * Decision by Carlos Pavajeau (GitHub CarlosPavajeau), 2026-12-10, and the message "Deja la celda vacía o
 * repite el valor".
 *
 * CSV as the sheet. For every sheet of text cells, writing it as CSV (comma or semicolon, quoted where a cell
 * needs it, with or without BOM, CRLF or LF, blank rows as empty lines or as separators only) and reading it
 * with `parseCsv` gives what `parseTable` gives for the sheet. `parseCsv`'s own comment states the CSV forms.
 *
 * No throw. For every sheet of cells and every CSV text, `parseTable` and `parseCsv` return a result, the
 * invoices or a message, and never throw.
 *
 * The models read the template's own catalogs (DIVIPOLA, the list columns' labels and codes): those are the
 * authority for what a label or a code means, not code that reads cells. The quantity and price model works
 * on decimal text and never on JavaScript numbers. The CSV law relates two runs of production, so its model
 * owes nothing but the equality; the no-throw law owes only that each call returns.
 *
 * Limits: row grouping by reference, the row and invoice caps, `locate`, `parseWorkbook`'s template check, and
 * the cells no law above names (taxes, units, the email and phone patterns) are not judged here.
 */
import * as fc from "fast-check";

import {
  identificationTypeOptions,
  paymentMeansOptions,
  paymentMethodOptions,
  personTypeOptions,
  taxLevelOptions,
  taxSchemeOptions,
} from "~/features/batches/columns";
import { parseCsv, parseTable, type Cell } from "~/features/batches/parse";
import { departments } from "~/features/setup/divipola";

/** The template's headers, in order (`public/plantillas/facturas-v1.xlsx`). */
const headers = [
  "Referencia",
  "Tipo de identificación",
  "Número de identificación",
  "DV",
  "Tipo de persona",
  "Nombre o razón social",
  "Responsabilidad fiscal",
  "Régimen de IVA",
  "Municipio",
  "Dirección",
  "Email",
  "Teléfono",
  "Forma de pago",
  "Medio de pago",
  "Fecha de vencimiento",
  "Código de producto",
  "Descripción",
  "Cantidad",
  "Unidad",
  "Precio unitario",
  "IVA",
  "Impuesto al consumo",
  "Notas",
] as const;

type Header = (typeof headers)[number];

function sheetRow(values: Partial<Record<Header, Cell>>): Cell[] {
  return headers.map((header) => values[header] ?? null);
}

/** A complete, valid invoice: every law changes only the cells it is about. */
const customer: Partial<Record<Header, Cell>> = {
  Referencia: "A",
  "Tipo de identificación": "NIT",
  "Número de identificación": "900123456",
  "Forma de pago": "De contado",
  "Medio de pago": "Efectivo",
};
const line: Partial<Record<Header, Cell>> = {
  Referencia: "A",
  Descripción: "Arriendo",
  Cantidad: "1",
  "Precio unitario": "1000",
  IVA: "IVA 19 %",
};

/** The first invoice of a result, as data: the item the API receives, and the cells blamed. */
function firstInvoice(cells: Cell[][]) {
  const parsed = parseTable(cells);
  if (!parsed.ok) {
    return { message: parsed.message };
  }
  const invoice = parsed.invoices[0];
  return { item: invoice?.item ?? null, errors: invoice?.errors ?? [] };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** A field of an observed value, read without trusting its shape. */
function fieldOf(value: unknown, key: string): unknown {
  return isRecord(value) ? value[key] : undefined;
}

type InvoiceSeen =
  | { message: string }
  | { item: Record<string, unknown> | null; errors: { row: unknown; column: unknown }[] };

function invoiceOf(trace: ReadonlyArray<Observation>): InvoiceSeen | undefined {
  const value = trace.find((observation) => observation.checkpoint === "invoice")?.value;
  if (!isRecord(value)) {
    return undefined;
  }
  if (typeof value.message === "string") {
    return { message: value.message };
  }
  const errors = Array.isArray(value.errors) ? value.errors.filter(isRecord) : [];
  return {
    item: isRecord(value.item) ? value.item : null,
    errors: errors.map((error) => ({ row: error.row, column: error.column })),
  };
}

/** The first line of an observed invoice, with one of its fields replaced: a calibration's wrong answer. */
function withValue(observation: Observation, path: string[], replacement: unknown): Observation {
  const replace = (value: unknown, [key, ...rest]: string[]): unknown => {
    if (key === undefined) {
      return replacement;
    }
    if (Array.isArray(value)) {
      const entries: unknown[] = value;
      return entries.map((entry, index) => (String(index) === key ? replace(entry, rest) : entry));
    }
    return isRecord(value) ? { ...value, [key]: replace(value[key], rest) } : value;
  };
  return { checkpoint: observation.checkpoint, value: replace(observation.value, path) };
}

const stripAccents = (value: string) => value.normalize("NFD").replace(/\p{Diacritic}/gu, "");

// ---------------------------------------------------------------------------------------------------------------
// Municipality

const municipalities = departments.flatMap((department) =>
  department.municipalities.map((municipality) => ({
    municipalityCode: municipality.code,
    cityName: municipality.name,
    departmentCode: department.code,
    departmentName: department.name,
  })),
);
const firstLeadingZero = municipalities.findIndex((municipality) =>
  municipality.municipalityCode.startsWith("0"),
);

const municipalityForms = [
  "label",
  "labelUpper",
  "labelPlain",
  "code",
  "codeShort",
  "number",
] as const;

type MunicipalityHistory = { municipality: number; form: (typeof municipalityForms)[number] };

/** How a person writes the municipality: the template's label in any case or accents, or its DANE code. */
function writeMunicipality(history: MunicipalityHistory): Cell {
  const municipality = municipalities[history.municipality];
  if (municipality === undefined) {
    throw new Error(`No municipality ${history.municipality}`);
  }
  const label = `${municipality.cityName} - ${municipality.departmentName}`;
  switch (history.form) {
    case "label":
      return label;
    case "labelUpper":
      return label.toUpperCase();
    case "labelPlain":
      return stripAccents(label).toLowerCase();
    case "code":
      return municipality.municipalityCode;
    case "codeShort":
      return municipality.municipalityCode.replace(/^0+/, "");
  }
  return Number(municipality.municipalityCode);
}

const municipalityLaw = "municipality by DANE code or label";

oracleProperty({
  id: "batch-parse/municipality",
  owns: ["src/features/batches/parse.ts#parseTable"],
  law: {
    statement:
      "For every municipality of the DIVIPOLA, its DANE code (a number or text, with or without its leading zeros) or its label as the template lists it, in any case and with or without accents, gives that municipality's address.",
    authority:
      "Decision by Carlos Pavajeau (GitHub CarlosPavajeau), 2026-12-10: no municipality is refused for how its code is written; parse.ts municipalityOf's message asks for the DANE code.",
    limits: "Labels with extra inner spaces and codes padded beyond five digits are not generated.",
  },
  histories: {
    arbitrary: fc.record({
      municipality: fc.integer({ min: 0, max: municipalities.length - 1 }),
      form: fc.constantFrom(...municipalityForms),
    }),
    runs: 100,
    fixedSeeds: [20261210],
    states: ["leading-zero-code-short", "label-plain", "number-cell"],
    constructed: [
      {
        name: "Antioquia code without its zero",
        enters: ["leading-zero-code-short"],
        build: (): MunicipalityHistory => ({ municipality: firstLeadingZero, form: "codeShort" }),
      },
      {
        name: "label without accents",
        enters: ["label-plain"],
        build: (generated): MunicipalityHistory => ({ ...generated, form: "labelPlain" }),
      },
      {
        name: "number cell",
        enters: ["number-cell"],
        build: (generated): MunicipalityHistory => ({ ...generated, form: "number" }),
      },
    ],
  },
  reached: (history) => [
    ...(history.form === "codeShort" &&
    municipalities[history.municipality]?.municipalityCode.startsWith("0")
      ? ["leading-zero-code-short"]
      : []),
    ...(history.form === "labelPlain" ? ["label-plain"] : []),
    ...(history.form === "number" ? ["number-cell"] : []),
  ],
  // The address the API receives: the DIVIPOLA entry, with the address line and the country.
  model: (history) => ({
    ...municipalities[history.municipality],
    line: "Calle 1",
    countryCode: "CO",
  }),
  driver: (history, observe) => {
    observe(
      "invoice",
      firstInvoice([
        [...headers],
        sheetRow({
          ...customer,
          ...line,
          Municipio: writeMunicipality(history),
          Dirección: "Calle 1",
        }),
      ]),
    );
  },
  check: (_history, trace, expected) => {
    const invoice = invoiceOf(trace);
    if (invoice === undefined || "message" in invoice) {
      return violation("invoice", "the file was refused as a whole", municipalityLaw);
    }
    return (
      differs("invoice", municipalityLaw, invoice.errors, []) ??
      differs("invoice", municipalityLaw, fieldOf(invoice.item?.customer, "address"), expected) ??
      pass
    );
  },
  calibrations: [
    {
      name: "the neighbouring municipality",
      law: municipalityLaw,
      history: { constructed: "Antioquia code without its zero" },
      corrupt: (trace) =>
        trace.map((observation) =>
          withValue(observation, ["item", "customer", "address", "municipalityCode"], "99999"),
        ),
    },
  ],
});

// ---------------------------------------------------------------------------------------------------------------
// Exact decimal

const decimalKinds = [
  "valid",
  "tooManyDecimals",
  "tooManyDigits",
  "thousands",
  "negative",
  "zeroQuantity",
] as const;

type DecimalHistory = {
  column: "Cantidad" | "Precio unitario";
  kind: (typeof decimalKinds)[number];
  integers: number;
  decimals: number;
  digits: number[];
  separator: "." | ",";
  cell: "text" | "number";
};

/**
 * The cell as written, and the decimal it means (with a dot), or null when the law refuses it. Legality lives
 * here: a number cell holds at most 15 significant digits, as Excel does, and its decimal is the one Excel
 * shows; a refused kind keeps its defect whatever digits were drawn.
 */
function writeDecimal(history: DecimalHistory): { cell: Cell; decimal: string | null } {
  const digit = (index: number) => String(history.digits[index % history.digits.length] ?? 0);
  const significant = history.cell === "number" ? 15 : 20;
  let integers = history.kind === "tooManyDigits" ? 15 : history.integers;
  let decimals = history.kind === "tooManyDecimals" ? 7 + (history.decimals % 3) : history.decimals;
  if (history.cell === "number" && history.kind === "tooManyDecimals") {
    // The extra decimals are the defect: the integer part yields to fit the cell's digits.
    integers = Math.min(integers, significant - decimals);
  } else if (history.cell === "number" && history.kind !== "tooManyDigits") {
    integers = Math.min(integers, significant);
    decimals = Math.min(decimals, Math.max(0, significant - integers));
  }
  let integerPart = Array.from({ length: integers }, (_, index) => digit(index)).join("");
  let fraction = Array.from({ length: decimals }, (_, index) => digit(integers + index)).join("");
  if (history.kind === "tooManyDigits" || history.kind === "negative") {
    integerPart = `${Math.max(1, Number(integerPart[0]))}${integerPart.slice(1)}`;
  }
  if (history.kind === "tooManyDecimals") {
    fraction = `${fraction.slice(0, -1)}${Math.max(1, Number(fraction.at(-1)))}`;
  }
  if (history.kind === "zeroQuantity") {
    integerPart = "0".repeat(integers);
    fraction = "0".repeat(decimals);
  }
  const written = fraction === "" ? integerPart : `${integerPart}.${fraction}`;
  const refused =
    history.kind === "tooManyDecimals" ||
    history.kind === "tooManyDigits" ||
    history.kind === "thousands" ||
    history.kind === "negative" ||
    (history.column === "Cantidad" && canonical(written) === "0");
  const decimal = refused ? null : canonical(written);
  if (history.kind === "thousands") {
    const groups = `${Math.max(1, Number(digit(0)))}${history.separator}${digit(1)}${digit(2)}${digit(3)}${history.separator}${digit(4)}${digit(5)}${digit(6)}`;
    return { cell: groups, decimal };
  }
  if (history.cell === "number") {
    const value = Number(written);
    return { cell: history.kind === "negative" ? -value : value, decimal };
  }
  const text = history.separator === "," ? written.replace(".", ",") : written;
  return { cell: history.kind === "negative" ? `-${text}` : text, decimal };
}

/** A decimal written with a dot, without the zeros that do not change its value: "007.50" → "7.5". */
function canonical(decimal: string): string {
  const [integerPart = "", fraction = ""] = decimal.split(".");
  const integers = integerPart.replace(/^0+(?=\d)/, "");
  const decimals = fraction.replace(/0+$/, "");
  return decimals === "" ? integers : `${integers}.${decimals}`;
}

/** What production put in the line, as decimal text: a JavaScript number is printed in its shortest form. */
function decimalText(value: unknown): string | null {
  if (typeof value === "number") {
    return Math.abs(value) < 1e21 && !String(value).includes("e")
      ? canonical(String(value))
      : String(value);
  }
  return typeof value === "string" ? canonical(value) : null;
}

const decimalLaw = "exact decimal";

oracleProperty({
  id: "batch-parse/exact-decimal",
  owns: ["src/features/batches/parse.ts#parseTable"],
  law: {
    statement:
      "For every quantity or unit price written with 1 to 14 integer digits and up to 6 decimals, with a comma or a dot, in a text or a number cell, the invoice carries exactly that decimal; more decimals, more integer digits, thousands separators, a minus sign, or a quantity of zero are refused at that cell.",
    authority:
      "Decision by Carlos Pavajeau (GitHub CarlosPavajeau), 2026-12-10: no conversion of the value; parse.ts decimal's comment; @Digits(integer = 14, fraction = 6) BigDecimal in apps/api InvoiceRequest.",
    limits:
      "A number cell is generated with at most 15 significant digits, as Excel stores them. Exponent and other number formats in text are not generated.",
  },
  histories: {
    arbitrary: fc.record({
      column: fc.constantFrom("Cantidad" as const, "Precio unitario" as const),
      kind: fc.constantFrom(...decimalKinds),
      integers: fc.integer({ min: 1, max: 14 }),
      decimals: fc.integer({ min: 0, max: 6 }),
      digits: fc.array(fc.integer({ min: 0, max: 9 }), { minLength: 21, maxLength: 21 }),
      separator: fc.constantFrom("." as const, "," as const),
      cell: fc.constantFrom("text" as const, "number" as const),
    }),
    runs: 200,
    fixedSeeds: [20261210],
    states: ["twenty-digit-text", "seven-decimal-number-cell", "zero-quantity"],
    constructed: [
      {
        name: "14 integer digits and 6 decimals as text",
        enters: ["twenty-digit-text"],
        build: (generated): DecimalHistory => ({
          ...generated,
          kind: "valid",
          cell: "text",
          integers: 14,
          decimals: 6,
          digits: generated.digits.map((digit, index) =>
            index === 0 ? Math.max(1, digit) : digit,
          ),
        }),
      },
      {
        name: "a number cell with seven decimals",
        enters: ["seven-decimal-number-cell"],
        build: (generated): DecimalHistory => ({
          ...generated,
          kind: "tooManyDecimals",
          cell: "number",
          integers: 1,
          decimals: 0,
        }),
      },
      {
        name: "a quantity of zero",
        enters: ["zero-quantity"],
        build: (generated): DecimalHistory => ({
          ...generated,
          column: "Cantidad",
          kind: "zeroQuantity",
        }),
      },
    ],
  },
  reached: (history) => {
    const states: string[] = [];
    if (
      history.kind === "valid" &&
      history.cell === "text" &&
      history.integers + history.decimals >= 20
    ) {
      states.push("twenty-digit-text");
    }
    if (history.kind === "tooManyDecimals" && history.cell === "number") {
      states.push("seven-decimal-number-cell");
    }
    if (history.kind === "zeroQuantity" && history.column === "Cantidad") {
      states.push("zero-quantity");
    }
    return states;
  },
  model: (history) => ({ column: history.column, decimal: writeDecimal(history).decimal }),
  driver: (history, observe) => {
    observe(
      "invoice",
      firstInvoice([
        [...headers],
        sheetRow({ ...customer, ...line, [history.column]: writeDecimal(history).cell }),
      ]),
    );
  },
  check: (_history, trace, expected) => {
    const invoice = invoiceOf(trace);
    if (invoice === undefined || "message" in invoice) {
      return violation("invoice", "the file was refused as a whole", decimalLaw);
    }
    if (expected.decimal === null) {
      return (
        differs("invoice", decimalLaw, invoice.item, null, "a refused value reached the invoice") ??
        differs(
          "invoice",
          decimalLaw,
          invoice.errors.map((error) => [error.row, error.column]),
          [[2, expected.column]],
          "the refusal blames another cell",
        ) ??
        pass
      );
    }
    const lines = invoice.item?.lines;
    const value = fieldOf(
      Array.isArray(lines) ? lines[0] : undefined,
      expected.column === "Cantidad" ? "quantity" : "unitPrice",
    );
    return (
      differs("invoice", decimalLaw, invoice.errors, []) ??
      differs("invoice", decimalLaw, decimalText(value), expected.decimal, "the decimal changed") ??
      pass
    );
  },
  calibrations: [
    {
      name: "a price rounded to a JavaScript number",
      law: decimalLaw,
      history: { constructed: "14 integer digits and 6 decimals as text" },
      corrupt: (trace) =>
        trace.map((observation) =>
          withValue(observation, ["item", "lines", "0", "unitPrice"], "1"),
        ),
    },
  ],
});

// ---------------------------------------------------------------------------------------------------------------
// Repeated value

type Option = { label: string; code: string };

/** Every way the template accepts to write one listed option: its label or its code, in any case or accents. */
function optionForms(option: Option): Cell[] {
  return [
    option.label,
    option.code,
    option.label.toUpperCase(),
    stripAccents(option.label).toLowerCase(),
    option.code.toLowerCase(),
  ];
}

const pad = (value: number) => String(value).padStart(2, "0");

/** For each invoice column, a few values, each with the cells that write it; text values may carry spaces. */
const repeatColumns: Partial<Record<Header, Cell[][]>> = {
  "Tipo de identificación": identificationTypeOptions.map(optionForms),
  "Número de identificación": ["900123456", "1234567", "800111222"].map((value) => [
    value,
    Number(value),
    ` ${value} `,
  ]),
  DV: ["0", "4", "9"].map((value) => [value, Number(value)]),
  "Tipo de persona": personTypeOptions.map(optionForms),
  "Nombre o razón social": ["Inmobiliaria Andina SAS", "Ferretería El Tornillo"].map((value) => [
    value,
    ` ${value}  `,
  ]),
  "Responsabilidad fiscal": taxLevelOptions.map(optionForms),
  "Régimen de IVA": taxSchemeOptions.map(optionForms),
  Municipio: [1, firstLeadingZero, municipalities.length - 1].map((municipality) =>
    municipalityForms.map((form) => writeMunicipality({ municipality, form })),
  ),
  Dirección: ["Calle 27 # 3-45", "Carrera 7 # 71-21"].map((value) => [value, ` ${value} `]),
  Email: ["ventas@andina.co", "pagos@tornillo.com"].map((value) => [value, ` ${value} `]),
  Teléfono: ["3001234567", "+57 (604) 555-1234"].map((value) => [value, ` ${value} `]),
  "Forma de pago": paymentMethodOptions.map(optionForms),
  "Medio de pago": paymentMeansOptions.map(optionForms),
  "Fecha de vencimiento": [
    [2026, 1, 5],
    [2026, 12, 15],
    [2027, 3, 9],
  ].map(([year = 0, month = 0, day = 0]) => {
    return [
      new Date(Date.UTC(year, month - 1, day)),
      `${year}-${pad(month)}-${pad(day)}`,
      `${pad(day)}/${pad(month)}/${year}`,
      `${day}/${month}/${year}`,
    ];
  }),
  Notas: ["Pago a 30 días", "Incluye instalación"].map((value) => [value, ` ${value} `]),
};
const repeatHeaders = headers.filter((header) => repeatColumns[header] !== undefined);

/** A cell each invoice column refuses, to repeat in a later row exactly as written. */
const invalidCells: Record<string, string> = {
  "Tipo de identificación": "Carné estudiantil",
  "Número de identificación": "1".repeat(21),
  DV: "12",
  "Tipo de persona": "Cooperativa",
  "Nombre o razón social": "x".repeat(451),
  "Responsabilidad fiscal": "Z-99",
  "Régimen de IVA": "Simple",
  Municipio: "Ciudad Gótica",
  Dirección: "x".repeat(301),
  Email: "ventas en andina.co",
  Teléfono: "tres cero cero",
  "Forma de pago": "Trueque",
  "Medio de pago": "Bitcoin",
  "Fecha de vencimiento": "31/02/2026",
  Notas: "x".repeat(501),
};

type RepeatHistory = {
  column: number;
  value: number;
  other: number;
  same: boolean;
  laterEmpty: boolean;
  firstInvalid: boolean;
  formFirst: number;
  formLater: number;
};

/** The two rows of one invoice: the column under test written one way first, and the same or another value later. */
function repeatPlan(history: RepeatHistory) {
  const header = repeatHeaders[history.column % repeatHeaders.length];
  if (header === undefined) {
    throw new Error(`No repeated column ${history.column}`);
  }
  const values = repeatColumns[header] ?? [];
  const first = values[history.value % values.length] ?? [];
  const laterValue = history.same
    ? first
    : (values[(history.value + 1 + (history.other % (values.length - 1))) % values.length] ?? []);
  const invalid = invalidCells[header] ?? "";
  // An invalid first cell is repeated as written; another value is then any valid one.
  const firstCell = history.firstInvalid
    ? invalid
    : (first[history.formFirst % first.length] ?? null);
  const laterCell = history.laterEmpty
    ? null
    : history.firstInvalid && history.same
      ? invalid
      : (laterValue[history.formLater % laterValue.length] ?? null);
  return { header, firstCell, laterCell };
}

const repeatLaw = "a later row repeats the value";

/**
 * The first row with the partners of the column under test filled, so that it cannot be refused for a missing
 * one: municipality and address go together, and a credit sale needs its due date.
 */
const repeatBase: Partial<Record<Header, Cell>> = {
  ...customer,
  Municipio: "Montería - Córdoba",
  Dirección: "Calle 1",
  "Fecha de vencimiento": "2026-12-31",
};

oracleProperty({
  id: "batch-parse/repeated-value",
  owns: ["src/features/batches/parse.ts#parseTable"],
  law: {
    statement:
      "For every invoice column, a later row of the same reference that is empty, or whose cell reads as the same value as the first row's (its very text included, even when the first row's is refused), is accepted; a cell that reads as another value is refused at that row and column.",
    authority:
      "Decision by Carlos Pavajeau (GitHub CarlosPavajeau), 2026-12-10: repeating means the same value, not the same text; parse.ts readInvoice's message “Deja la celda vacía o repite el valor”.",
    limits:
      "Free text (name, address, email, phone, notes) is the same value when equal after trimming; its case is part of the value.",
  },
  histories: {
    arbitrary: fc.record({
      column: fc.integer({ min: 0, max: repeatHeaders.length - 1 }),
      value: fc.integer({ min: 0, max: 50 }),
      other: fc.integer({ min: 0, max: 50 }),
      same: fc.boolean(),
      laterEmpty: fc.boolean(),
      firstInvalid: fc.boolean(),
      formFirst: fc.integer({ min: 0, max: 9 }),
      formLater: fc.integer({ min: 0, max: 9 }),
    }),
    runs: 200,
    fixedSeeds: [20261210],
    states: ["same-value-other-form", "other-value", "refused-value-repeated"],
    constructed: [
      {
        name: "NIT then nit",
        enters: ["same-value-other-form"],
        build: (): RepeatHistory => ({
          column: 0,
          value: identificationTypeOptions.findIndex((option) => option.code === "NIT"),
          other: 0,
          same: true,
          laterEmpty: false,
          firstInvalid: false,
          formFirst: 0,
          formLater: 4,
        }),
      },
      {
        name: "a refused value repeated as written",
        enters: ["refused-value-repeated"],
        build: (generated): RepeatHistory => ({
          ...generated,
          same: true,
          laterEmpty: false,
          firstInvalid: true,
        }),
      },
      {
        name: "another value later",
        enters: ["other-value"],
        build: (generated): RepeatHistory => ({
          ...generated,
          same: false,
          laterEmpty: false,
          firstInvalid: false,
        }),
      },
    ],
  },
  reached: (history) => {
    const plan = repeatPlan(history);
    if (history.laterEmpty) {
      return [];
    }
    if (!history.same) {
      return ["other-value"];
    }
    if (history.firstInvalid) {
      return ["refused-value-repeated"];
    }
    return plan.firstCell !== plan.laterCell ? ["same-value-other-form"] : [];
  },
  // The first row is blamed for its own refused value; row 3 only when it writes another value.
  model: (history) => {
    const header = repeatPlan(history).header;
    return {
      blamed: [
        ...(history.firstInvalid ? [[2, header]] : []),
        ...(history.laterEmpty || history.same ? [] : [[3, header]]),
      ],
    };
  },
  driver: (history, observe) => {
    const plan = repeatPlan(history);
    observe(
      "invoice",
      firstInvoice([
        [...headers],
        sheetRow({ ...repeatBase, ...line, [plan.header]: plan.firstCell }),
        sheetRow({ ...line, [plan.header]: plan.laterCell }),
      ]),
    );
  },
  check: (_history, trace, expected) => {
    const invoice = invoiceOf(trace);
    if (invoice === undefined || "message" in invoice) {
      return violation("invoice", "the file was refused as a whole", repeatLaw);
    }
    const blamed = invoice.errors
      .map((error) => [error.row, error.column])
      .toSorted((a, b) => Number(a[0]) - Number(b[0]));
    return (
      differs("invoice", repeatLaw, blamed, expected.blamed, "the rows blamed differ") ??
      differs(
        "invoice",
        repeatLaw,
        invoice.item === null,
        expected.blamed.length > 0,
        "an invoice with an error has an item, or one without has none",
      ) ??
      pass
    );
  },
  calibrations: [
    {
      name: "a repeated value refused",
      law: repeatLaw,
      history: { constructed: "NIT then nit" },
      corrupt: (trace) =>
        trace.map((observation) => ({
          ...observation,
          value: {
            item: null,
            errors: [{ row: 3, column: "Tipo de identificación", message: "x" }],
          },
        })),
    },
  ],
});

// ---------------------------------------------------------------------------------------------------------------
// CSV as the sheet

/** Cells a person types, including the ones a CSV must quote: separators, quotes, line breaks. */
const textCells = [
  "",
  "A",
  "B",
  "NIT",
  "900123456",
  "De contado",
  "Efectivo",
  "Arriendo",
  "Arriendo, local 2",
  "Asesoría; soporte",
  'Pieza 3/4" "grande"',
  "línea 1\nlínea 2",
  "1,5",
  "1000.25",
  "IVA 19 %",
  "  espacios  ",
  "Montería - Córdoba",
  "5001",
  "15/12/2026",
  "Pago | mensual | anticipado",
  "col\tumna\tcon\ttabs",
];

type CsvHistory = {
  rows: { blank: boolean; cells: number[]; noise: string }[];
  noiseColumn: number;
  rotate: number;
  separator: "," | ";";
  bom: boolean;
  newline: "\r\n" | "\n";
  blankAsSeparators: boolean;
  quoteAll: boolean;
};

/** More rows than `parseCsv` reads to guess the separator (20), so a long file shows what the guess costs. */
const csvRowsMax = 25;

const csvArbitrary = fc.record({
  rows: fc.array(
    fc.record({
      blank: fc.boolean(),
      cells: fc.array(fc.integer({ min: 0, max: textCells.length - 1 }), {
        minLength: headers.length,
        maxLength: headers.length,
      }),
      noise: fc.string({ unit: "binary", maxLength: 6 }),
    }),
    { minLength: 1, maxLength: csvRowsMax },
  ),
  noiseColumn: fc.integer({ min: 0, max: headers.length - 1 }),
  rotate: fc.integer({ min: 0, max: headers.length - 1 }),
  separator: fc.constantFrom("," as const, ";" as const),
  bom: fc.boolean(),
  newline: fc.constantFrom("\r\n" as const, "\n" as const),
  blankAsSeparators: fc.boolean(),
  quoteAll: fc.boolean(),
});

/** A cell that opens a quote and never closes it: written raw, as a person's typo leaves it. */
type Opener = { row: number; column: number };

const quoteSensitive = /["\r\n,;]/;

function csvPlan(history: CsvHistory, opener?: Opener) {
  const order = headers.map((_, index) => (index + history.rotate) % headers.length);
  const sheet: string[][] = [
    order.map((index) => headers[index] ?? ""),
    ...history.rows.map((row, rowIndex) =>
      order.map((index, position) => {
        // From the opener on, no cell may hold a quote (or need one), so nothing closes the open quote.
        const afterOpener = opener !== undefined && rowIndex + 1 >= opener.row;
        if (row.blank && !(afterOpener && rowIndex + 1 === opener.row)) {
          return "";
        }
        const cell =
          position === history.noiseColumn % headers.length
            ? row.noise
            : (textCells[(row.cells[index] ?? 0) % textCells.length] ?? "");
        return afterOpener && quoteSensitive.test(cell) ? "Arriendo" : cell;
      }),
    ),
  ];
  const quote = (cell: string) =>
    history.quoteAll || /["\r\n]/.test(cell) || cell.includes(history.separator)
      ? `"${cell.replaceAll('"', '""')}"`
      : cell;
  const lines = sheet.map((cells, rowIndex) =>
    cells.every((cell) => cell === "") && !history.blankAsSeparators && rowIndex !== opener?.row
      ? ""
      : cells
          .map((cell, position) =>
            rowIndex === opener?.row && position === opener.column ? `"${cell}` : quote(cell),
          )
          .join(history.separator),
  );
  return { sheet, csv: `${history.bom ? "﻿" : ""}${lines.join(history.newline)}` };
}

const csvLaw = "CSV reads as the sheet";

oracleProperty({
  id: "batch-parse/csv-as-sheet",
  owns: ["src/features/batches/parse.ts#parseCsv"],
  law: {
    statement:
      "For every sheet of text cells, writing it as CSV (comma or semicolon, quoted where a cell needs it or every cell quoted, with or without BOM, CRLF or LF, blank rows as empty lines or as separators only) and reading it with parseCsv gives what parseTable gives for the sheet.",
    authority:
      "parse.ts parseCsv: “A CSV with the template's headers, separated by commas or semicolons, in UTF-8 with or without BOM”; tests/unit/batch-parse.test.ts “detects commas and semicolons, with or without BOM”.",
    limits:
      "Sheets wholly empty are left to the no-throw law: parseCsv names them empty before parseTable sees them.",
  },
  histories: {
    arbitrary: csvArbitrary,
    runs: 100,
    fixedSeeds: [20261210],
    states: ["semicolon-with-commas", "blank-line", "long-file"],
    constructed: [
      {
        name: "semicolons and decimal commas",
        enters: ["semicolon-with-commas"],
        build: (generated): CsvHistory => ({
          ...generated,
          separator: ";",
          rows: generated.rows.map((row) => ({
            blank: false,
            cells: row.cells.map(() => 12),
            noise: row.noise,
          })),
        }),
      },
      {
        name: "a blank line between rows",
        enters: ["blank-line"],
        build: (generated): CsvHistory => ({
          ...generated,
          blankAsSeparators: false,
          rows: [
            { blank: false, cells: headers.map(() => 1), noise: "" },
            { blank: true, cells: headers.map(() => 0), noise: "" },
            ...generated.rows
              .slice(0, 4)
              .map((row) => ({ blank: false, cells: row.cells, noise: row.noise })),
          ],
        }),
      },
      {
        name: "a file longer than the separator guess",
        enters: ["long-file"],
        build: (generated): CsvHistory => ({
          ...generated,
          rows: Array.from(
            { length: csvRowsMax },
            (_, index) => generated.rows[index % generated.rows.length],
          ).filter((row) => row !== undefined),
        }),
      },
    ],
  },
  // Guessing the separator reads a bounded preview, among commas and semicolons only: reading more is a cost.
  work: { ratio: 1 },
  reached: (history) => [
    ...(history.separator === ";" &&
    history.rows.some(
      (row) => !row.blank && row.cells.some((cell) => textCells[cell]?.includes(",")),
    )
      ? ["semicolon-with-commas"]
      : []),
    ...(!history.blankAsSeparators && history.rows.some((row) => row.blank) ? ["blank-line"] : []),
    ...(history.rows.length > 20 ? ["long-file"] : []),
  ],
  // A relation between two runs: the CSV owes what the sheet gives, so the model owes nothing of its own.
  model: () => null,
  driver: (history, observe) => {
    const plan = csvPlan(history);
    observe("sheet", parseTable(plan.sheet));
    observe("csv", parseCsv(plan.csv));
  },
  check: (_history, trace) => {
    const sheet = trace.find((observation) => observation.checkpoint === "sheet")?.value;
    const csv = trace.find((observation) => observation.checkpoint === "csv")?.value;
    return differs("csv", csvLaw, csv, sheet, "the CSV reads differently from its sheet") ?? pass;
  },
  calibrations: [
    {
      name: "a CSV row lost",
      law: csvLaw,
      history: { constructed: "a blank line between rows" },
      corrupt: (trace) =>
        trace.map((observation) =>
          observation.checkpoint === "csv"
            ? { ...observation, value: { ok: false, message: "El archivo está vacío." } }
            : observation,
        ),
    },
  ],
});

// ---------------------------------------------------------------------------------------------------------------
// Unclosed quote

type QuoteHistory = { sheet: CsvHistory; row: number; column: number };

/** The opener goes in a data row (the header is row 1), at any column of the rotated order. */
function quotePlan(history: QuoteHistory) {
  const opener = {
    row: 1 + (history.row % history.sheet.rows.length),
    column: history.column % headers.length,
  };
  return { opener, csv: csvPlan(history.sheet, opener).csv };
}

const quoteLaw = "an unclosed quote names its row";

oracleProperty({
  id: "batch-parse/unclosed-quote",
  owns: ["src/features/batches/parse.ts#parseCsv"],
  law: {
    statement:
      "For every CSV in which a cell of row N opens a quote that nothing after it closes, parseCsv refuses the whole file with “Hay comillas sin cerrar en la fila N”, counting rows as the sheet does (a quoted line break stays in its row; blank lines count).",
    authority:
      "Decision by Carlos Pavajeau (GitHub CarlosPavajeau), 2026-12-10; tests/unit/batch-parse.test.ts “refuses a file with a quote left open instead of joining the next rows into one cell”.",
    limits:
      "Only a quote that opens a cell is generated: a quote inside an unquoted cell is read as a character, which no law here decides.",
  },
  histories: {
    arbitrary: fc.record({
      sheet: csvArbitrary,
      row: fc.integer({ min: 0, max: csvRowsMax }),
      column: fc.integer({ min: 0, max: headers.length - 1 }),
    }),
    runs: 100,
    fixedSeeds: [20261210],
    states: ["quoted-line-break-before", "last-row"],
    constructed: [
      {
        name: "a quoted line break before the opener",
        enters: ["quoted-line-break-before"],
        build: (generated): QuoteHistory => ({
          ...generated,
          row: 1,
          sheet: {
            ...generated.sheet,
            rows: [
              { blank: false, cells: headers.map(() => 11), noise: "" },
              ...generated.sheet.rows.slice(0, 3),
            ],
          },
        }),
      },
      {
        name: "the opener in the last row",
        enters: ["last-row"],
        build: (generated): QuoteHistory => ({
          ...generated,
          row: generated.sheet.rows.length - 1,
        }),
      },
    ],
  },
  reached: (history) => {
    const { opener } = quotePlan(history);
    const before = history.sheet.rows.slice(0, opener.row - 1);
    return [
      ...(before.some(
        (row) => !row.blank && row.cells.some((cell) => textCells[cell]?.includes("\n")),
      )
        ? ["quoted-line-break-before"]
        : []),
      ...(opener.row === history.sheet.rows.length ? ["last-row"] : []),
    ];
  },
  // The row as the sheet numbers it: the header is 1, each data row one more, whatever its line breaks.
  model: (history) => `Hay comillas sin cerrar en la fila ${quotePlan(history).opener.row + 1}.`,
  driver: (history, observe) => {
    observe("parseCsv", parseCsv(quotePlan(history).csv));
  },
  check: (_history, trace, expected) => {
    const result = trace.find((observation) => observation.checkpoint === "parseCsv")?.value;
    const message = fieldOf(result, "message");
    return (
      differs("parseCsv", quoteLaw, fieldOf(result, "ok"), false, "the file was read") ??
      (typeof message === "string" && message.startsWith(expected)
        ? pass
        : violation("parseCsv", "the message names another row, or no row", quoteLaw, {
            actual: message,
            expected,
          }))
    );
  },
  calibrations: [
    {
      name: "the row after the opener",
      law: quoteLaw,
      history: { constructed: "the opener in the last row" },
      corrupt: (trace) =>
        trace.map((observation) =>
          withValue(observation, ["message"], "Hay comillas sin cerrar en la fila 99."),
        ),
    },
  ],
});

// ---------------------------------------------------------------------------------------------------------------
// No throw

type AnyCell =
  | { kind: "text"; text: string }
  | { kind: "number"; number: number }
  | { kind: "boolean"; flag: boolean }
  | { kind: "date"; time: number }
  | { kind: "empty" };

type NoThrowHistory = {
  headerRow: boolean;
  rows: AnyCell[][];
  csv: string;
};

const anyCell = fc.oneof(
  fc.record({
    kind: fc.constant("text" as const),
    text: fc.string({ unit: "binary", maxLength: 12 }),
  }),
  fc.record({ kind: fc.constant("number" as const), number: fc.double() }),
  fc.record({ kind: fc.constant("boolean" as const), flag: fc.boolean() }),
  fc.record({ kind: fc.constant("date" as const), time: fc.integer({ min: -9e15, max: 9e15 }) }),
  fc.record({ kind: fc.constant("empty" as const) }),
);

function toSheetCell(cell: AnyCell): Cell {
  switch (cell.kind) {
    case "text":
      return cell.text;
    case "number":
      return cell.number;
    case "boolean":
      return cell.flag;
    case "date":
      // Beyond ±8.64e15 ms a Date is invalid, which a spreadsheet reader can hand over too.
      return new Date(cell.time);
  }
  return null;
}

const noThrowLaw = "never throws";

function outcome(run: () => { ok: boolean }) {
  try {
    return { returned: run().ok ? "invoices" : "message" };
  } catch (error) {
    return { threw: error instanceof Error ? `${error.name}: ${error.message}` : String(error) };
  }
}

oracleProperty({
  id: "batch-parse/no-throw",
  // Same bound as the CSV law: the separator guess reads a bounded preview, among commas and semicolons.
  work: { ratio: 1 },
  owns: ["src/features/batches/parse.ts#parseTable", "src/features/batches/parse.ts#parseCsv"],
  law: {
    statement:
      "For every sheet of cells and every CSV text, parseTable and parseCsv return a result, the invoices or a message, and never throw.",
    authority:
      "parse.ts ParsedFile: a file is either invoices or a message; the batch page shows the message (features/batches/read.worker.ts).",
    limits: "Only the return is judged here; what each result holds is the other laws'.",
  },
  histories: {
    arbitrary: fc.record({
      headerRow: fc.boolean(),
      rows: fc.array(fc.array(anyCell, { maxLength: headers.length + 2 }), { maxLength: 5 }),
      csv: fc.string({ unit: "binary", maxLength: 80 }),
    }),
    runs: 200,
    fixedSeeds: [20261210],
    states: ["template-headers"],
    constructed: [
      {
        name: "template headers, odd cells",
        enters: ["template-headers"],
        build: (generated): NoThrowHistory => ({ ...generated, headerRow: true }),
      },
    ],
  },
  reached: (history) => (history.headerRow ? ["template-headers"] : []),
  model: () => ({ returned: true }),
  driver: (history, observe) => {
    const body = history.rows.map((cells) => cells.map(toSheetCell));
    const sheet = history.headerRow ? [[...headers], ...body] : body;
    observe(
      "parseTable",
      outcome(() => parseTable(sheet)),
    );
    const csvText = history.headerRow ? `${headers.join(";")}\n${history.csv}` : history.csv;
    observe(
      "parseCsv",
      outcome(() => parseCsv(csvText)),
    );
  },
  check: (_history, trace) => {
    for (const observation of trace) {
      if (isRecord(observation.value) && "threw" in observation.value) {
        return violation(observation.checkpoint, "the call threw", noThrowLaw, {
          actual: observation.value,
          expected: "a result",
        });
      }
    }
    return trace.length === 2 ? pass : violation("parseCsv", "a call was not made", noThrowLaw);
  },
  calibrations: [
    {
      name: "a throw",
      law: noThrowLaw,
      history: { constructed: "template headers, odd cells" },
      corrupt: (trace) =>
        trace.map((observation) => ({ ...observation, value: { threw: "Error: boom" } })),
    },
  ],
});
