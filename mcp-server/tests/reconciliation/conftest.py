"""Shared fixtures: invoice, bank, and ledger source files written to disk,
plus a minimal text-based PDF builder (no external PDF-writing dependency).
"""

from __future__ import annotations

import io
from pathlib import Path

import pytest

INVOICES_CSV = """Invoice Number,Customer,Invoice Date,Total Amount,Description
INV-001,Acme Corp,2024-01-05,1200.00,Consulting services
INV-002,Globex,2024-01-07,3400.00,Licensing fee
INV-003,Initech,2024-01-12,800.00,Support contract
INV-004,Hooli,2024-01-25,500.00,Setup fee
"""

BANK_CSV = """Date,Description,Reference,Amount
2024-01-05,Payment received INV-001,INV-001,1200.00
2024-01-07,Wire receipt INV-002,INV-002,3400.00
2024-01-10,Bank service fee,FEE-01,-25.00
2024-01-12,Payment received INV-003,INV-003,800.00
2024-01-15,Deposit branch,DEP-002,1500.00
2024-01-15,Deposit branch,DEP-002,1500.00
"""

LEDGER_CSV = """Posted Date,Memo,Ref,Debit,Credit
01/05/2024,Receipt INV-001,INV-001,1200.00,
01/07/2024,Receipt INV-002,INV-002,3400.00,
01/12/2024,Receipt INV-003,INV-003,800.00,
01/15/2024,Branch deposit,DEP-002,1500.00,
01/20/2024,Check issued to Hooli,CHK-1003,,950.00
"""

CHART = {
    "accounts": [
        {"code": "1000", "name": "Cash", "rules": [{"contains": "deposit"}]},
        {"code": "6100", "name": "Bank Fees", "rules": [{"contains": "fee"}]},
        {"code": "4000", "name": "Revenue", "rules": [{"reference_prefix": "INV"}]},
    ]
}

PDF_LINES = [
    "2024-01-05 Payment received INV-001 1200.00",
    "2024-01-07 Wire receipt INV-002 3400.00",
    "2024-01-10 Bank service fee 25.00",
]


def build_pdf(lines: list[str]) -> bytes:
    """Build a minimal valid text-based PDF. Empty lines list yields a
    document with no extractable text (stands in for a scanned PDF)."""

    def esc(t: str) -> str:
        return t.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")

    content_lines = []
    y = 720
    for line in lines:
        content_lines.append(f"BT /F1 10 Tf 50 {y} Td ({esc(line)}) Tj ET")
        y -= 14
    stream = "\n".join(content_lines).encode()

    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
        b"/Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        b"<< /Length " + str(len(stream)).encode() + b" >>\nstream\n" + stream + b"\nendstream",
    ]

    out = io.BytesIO()
    out.write(b"%PDF-1.4\n")
    offsets = []
    for i, obj in enumerate(objects, start=1):
        offsets.append(out.tell())
        out.write(f"{i} 0 obj\n".encode())
        out.write(obj)
        out.write(b"\nendobj\n")
    xref_pos = out.tell()
    out.write(f"xref\n0 {len(objects) + 1}\n".encode())
    out.write(b"0000000000 65535 f \n")
    for off in offsets:
        out.write(f"{off:010d} 00000 n \n".encode())
    out.write(
        f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\nstartxref\n{xref_pos}\n%%EOF".encode()
    )
    return out.getvalue()


@pytest.fixture
def source_files(tmp_path: Path) -> dict[str, list[str]]:
    """Write the three source groups to disk; return file references."""
    inv = tmp_path / "invoices.csv"
    bank = tmp_path / "bank.csv"
    led = tmp_path / "ledger.csv"
    inv.write_text(INVOICES_CSV, encoding="utf-8")
    bank.write_text(BANK_CSV, encoding="utf-8")
    led.write_text(LEDGER_CSV, encoding="utf-8")
    return {
        "invoices": [str(inv)],
        "bank_statements": [str(bank)],
        "ledger_transactions": [str(led)],
    }


@pytest.fixture
def pdf_file(tmp_path: Path) -> str:
    path = tmp_path / "statement.pdf"
    path.write_bytes(build_pdf(PDF_LINES))
    return str(path)


@pytest.fixture
def scanned_pdf_file(tmp_path: Path) -> str:
    path = tmp_path / "scanned.pdf"
    path.write_bytes(build_pdf([]))
    return str(path)


@pytest.fixture
def chart() -> dict:
    return CHART
