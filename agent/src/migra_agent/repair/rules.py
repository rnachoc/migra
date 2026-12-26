"""Every rule, in the order in which they run.

Author: Ignacio Rodriguez Caro
"""

from __future__ import annotations

from . import (
    base64_import,
    empty_strings,
    joda_formatters,
    log4j_properties,
    plain_passwords,
    suffix_patterns,
    unused_library,
)
from .rule import Rule

# The library goes last, because the other rules remove what still names it.
ALL_RULES: tuple[Rule, ...] = (
    log4j_properties.RULE,
    empty_strings.RULE,
    joda_formatters.RULE,
    plain_passwords.RULE,
    suffix_patterns.RULE,
    base64_import.RULE,
    *unused_library.RULES,
)
