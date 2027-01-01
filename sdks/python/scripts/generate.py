"""Regenerates the generated part of the cetus package (GENERATED) from the public OpenAPI spec.

    uv run --locked --group generate scripts/generate.py   (or mise run sdks from the repository root)

The spec's tags (Spanish, for the docs) and operation ids (ClassName_method) are rewritten first, so the modules read
`cetus.api.invoices.create` instead of `cetus.api.facturas.invoice_resource_create`. A new resource class must be added
to RESOURCES, or the generation fails.
"""

import json
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SPEC = ROOT.parent.parent / "apps" / "docs" / "public" / "openapi.public.json"
PACKAGE = ROOT / "cetus"
# What the generator writes; the rest of the package (__init__.py, _core.py, py.typed) is written by hand.
GENERATED = ["api", "models", "client.py", "errors.py", "types.py"]

RESOURCES = {
    "InvoiceResource": "invoices",
    "CreditNoteResource": "credit_notes",
    "DebitNoteResource": "debit_notes",
    "PosTicketResource": "pos_tickets",
    "PosAdjustmentNoteResource": "pos_adjustment_notes",
    "InvoiceBatchResource": "invoice_batches",
    "CustomerResource": "customers",
    "ProductResource": "products",
    "PublicIssuerResource": "issuers",
}


def rewrite(spec: dict) -> dict:
    for item in spec["paths"].values():
        for operation in item.values():
            resource, _, method = operation["operationId"].partition("_")
            if resource not in RESOURCES or not method:
                sys.exit(f"{operation['operationId']}: add {resource} to RESOURCES in scripts/generate.py")
            operation["tags"] = [RESOURCES[resource]]
            operation["operationId"] = method
    spec.pop("tags", None)
    return spec


def main() -> None:
    spec = rewrite(json.loads(SPEC.read_text(encoding="utf-8")))
    with tempfile.TemporaryDirectory() as tmp:
        source = Path(tmp) / "openapi.json"
        source.write_text(json.dumps(spec, ensure_ascii=False), encoding="utf-8")
        config = Path(tmp) / "config.json"
        config.write_text(
            json.dumps(
                {
                    "package_name_override": "cetus",
                    "project_name_override": "cetus",
                    "post_hooks": ["ruff check . --fix-only --quiet", "ruff format . --quiet"],
                }
            ),
            encoding="utf-8",
        )
        output = Path(tmp) / "out"
        subprocess.run(
            [
                "openapi-python-client",
                "generate",
                "--path",
                str(source),
                "--config",
                str(config),
                "--meta",
                "none",
                "--output-path",
                str(output),
            ],
            check=True,
        )
        for name in GENERATED:
            target = PACKAGE / name
            if target.is_dir():
                shutil.rmtree(target)
            else:
                target.unlink(missing_ok=True)
            source_path = output / name
            if source_path.is_dir():
                shutil.copytree(source_path, target, ignore=shutil.ignore_patterns(".ruff_cache"))
            else:
                shutil.copy2(source_path, target)


if __name__ == "__main__":
    main()
