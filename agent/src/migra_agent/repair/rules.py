"""Every rule, in the order in which they run.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

from . import base64_import, joda_formatters, log4j_properties, plain_passwords, unused_library
from .rule import Rule

# The library goes last, because the other rules remove what still names it.
ALL_RULES: tuple[Rule, ...] = (
    log4j_properties.RULE,
    joda_formatters.RULE,
    plain_passwords.RULE,
    base64_import.RULE,
    *unused_library.RULES,
)
