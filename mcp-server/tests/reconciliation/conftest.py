"""Shared fixtures: sample bank statement, ledger export, and chart of accounts."""

from __future__ import annotations

import base64

import pytest

BANK_CSV = """Date,Description,Reference,Amount
2024-01-02,Opening deposit,DEP-001,5000.00
2024-01-05,Check payment to Acme,CHK-1001,-1200.00
2024-01-07,Wire receipt from Globex,WIRE-200,3400.00
2024-01-10,Bank service fee,FEE-01,-25.00
2024-01-12,Check payment to Initech,CHK-1002,-800.00
2024-01-15,Deposit branch,DEP-002,1500.00
2024-01-15,Deposit branch,DEP-002,1500.00
"""

LEDGER_CSV = """Posted Date,Memo,Ref,Debit,Credit
01/02/2024,Opening deposit,DEP-001,,5000.00
01/05/2024,Payment to Acme,CHK-1001,1200.00,
01/06/2024,Wire receipt Globex,WIRE-200,,3400.00
01/12/2024,Payment to Initech,CHK-1002,800.00,
01/20/2024,Check issued to Hooli,CHK-1003,950.00,
"""

CHART = {
    "accounts": [
        {"code": "1000", "name": "Cash", "rules": [{"contains": "deposit"}]},
        {"code": "6100", "name": "Bank Fees", "rules": [{"contains": "fee"}]},
        {"code": "5000", "name": "Accounts Payable", "rules": [{"reference_prefix": "CHK"}]},
        {"code": "4000", "name": "Revenue", "rules": [{"contains": "receipt"}]},
    ]
}


@pytest.fixture
def bank_csv_b64() -> str:
    return base64.b64encode(BANK_CSV.encode()).decode()


@pytest.fixture
def ledger_csv_b64() -> str:
    return base64.b64encode(LEDGER_CSV.encode()).decode()


@pytest.fixture
def chart() -> dict:
    return CHART
