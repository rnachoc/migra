"""Domain of Brisa Pedidos: entities, fields and seeded sample data. All data is fictional.

Author: Ignacio Rodriguez Caro
"""

from dataclasses import dataclass
from decimal import Decimal

from .seed import Chooser

# Field kinds: str, int, dec, date, bool.


@dataclass(frozen=True)
class Field:
    """A field of an entity. `length` only matters for text."""

    name: str
    kind: str
    length: int = 0

    @property
    def column(self) -> str:
        """Name of the column in the database."""
        return snake(self.name)


@dataclass(frozen=True)
class Entity:
    """An entity of the app, with the prefix of its codes. Id, code and name are always there and not in `fields`."""

    name: str
    code_prefix: str
    fields: tuple[Field, ...]

    @property
    def table(self) -> str:
        """Name of the table in the database."""
        return snake(self.name)

    @property
    def var(self) -> str:
        """Name for a Java variable of this entity."""
        return self.name[0].lower() + self.name[1:]

    @property
    def path(self) -> str:
        """Name of the entity in the URLs, in plural."""
        return snake(self.name).replace("_", "-") + "s"


def snake(name: str) -> str:
    """Turns camel case into snake case."""
    out = []
    for i, ch in enumerate(name):
        if ch.isupper() and i:
            out.append("_")
        out.append(ch.lower())
    return "".join(out)


def _f(spec: str) -> Field:
    """Reads a field from the short form name:kind:length."""
    name, kind, *rest = spec.split(":")
    return Field(name, kind, int(rest[0]) if rest else 0)


def _e(name: str, prefix: str, *specs: str) -> Entity:
    """Builds an entity from fields in the short form."""
    return Entity(name, prefix, tuple(_f(s) for s in specs))


# Present in every variant: the trap features use them.
CORE = (
    _e("Customer", "CLI", "taxId:str:12", "email:str:80", "creditLimit:dec", "active:bool", "since:date"),
    _e("Product", "SKU", "price:dec", "familyCode:str:8", "unitsPerBox:int", "discontinued:bool"),
    _e("SalesOrder", "PED", "customerId:int", "orderDate:date", "total:dec", "status:str:12", "urgent:bool"),
)

# The seed picks some of these.
POOL = (
    _e("Warehouse", "ALM", "city:str:40", "capacity:int", "refrigerated:bool", "opened:date"),
    _e("Supplier", "PRV", "taxId:str:12", "phone:str:20", "paymentDays:int", "preferred:bool"),
    _e("DeliveryRoute", "RUT", "zoneCode:str:8", "stops:int", "distanceKm:dec", "nightShift:bool"),
    _e("Driver", "CON", "licence:str:16", "hiredOn:date", "hourlyRate:dec", "available:bool"),
    _e("Vehicle", "VEH", "plate:str:10", "payloadKg:int", "lastService:date", "electric:bool"),
    _e("PriceList", "TAR", "validFrom:date", "validTo:date", "markup:dec", "published:bool"),
    _e("Promotion", "PRO", "startsOn:date", "endsOn:date", "percent:dec", "stackable:bool"),
    _e("Shipment", "ENV", "orderId:int", "shippedOn:date", "weightKg:dec", "delivered:bool"),
    _e("ReturnNote", "DEV", "orderId:int", "reason:str:60", "returnedOn:date", "restocked:bool"),
    _e("CreditNote", "ABO", "invoiceId:int", "amount:dec", "issuedOn:date", "applied:bool"),
    _e("Category", "CAT", "parentId:int", "sortOrder:int", "visible:bool"),
    _e("Brand", "MAR", "country:str:30", "since:date", "privateLabel:bool"),
    _e("SalesRep", "COM", "email:str:80", "commission:dec", "zoneCode:str:8", "active:bool"),
    _e("SalesZone", "ZON", "region:str:40", "targetAmount:dec", "active:bool"),
    _e("Payment", "PAG", "invoiceId:int", "amount:dec", "paidOn:date", "reconciled:bool"),
    _e("Invoice", "FAC", "orderId:int", "issuedOn:date", "amount:dec", "paid:bool"),
)

FIRST_NAMES = (
    "Lucía",
    "Martín",
    "Carmen",
    "Javier",
    "Elena",
    "Pablo",
    "Nuria",
    "Andrés",
    "Begoña",
    "Íñigo",
    "Rocío",
    "Tomás",
    "Ainhoa",
    "Sergio",
    "Marta",
    "Joaquín",
)
LAST_NAMES = (
    "Núñez",
    "García",
    "Peña",
    "Ibáñez",
    "Muñoz",
    "Ortega",
    "Castaño",
    "Gómez",
    "Señor",
    "Vidal",
    "Ruiz",
    "Mariño",
)
WORDS = ("Norte", "Sur", "Levante", "Poniente", "Centro", "Costa", "Sierra", "Valle", "Puerto", "Ribera")

ROWS_PER_ENTITY = 12


def entities(chooser: Chooser) -> list[Entity]:
    """Returns the entities of a variant: the fixed ones and 12 to 14 that the seed picks."""
    extra = chooser.between("entity-count", 12, 14)
    return list(CORE) + chooser.sample("entities", POOL, extra)


def code(entity: Entity, row: int) -> str:
    """Business code of a row, such as CLI-000001."""
    return f"{entity.code_prefix}-{row:06d}"


def value(chooser: Chooser, entity: Entity, field: Field, row: int) -> object:
    """Sample value for one cell. Deterministic for (seed, variant, entity, field, row)."""
    label = f"data/{entity.name}/{field.name}/{row}"
    n = chooser.number(label)
    if entity.name == "Customer" and field.name == "active":
        return row % 4 != 2  # row 2 is inactive in every variant: an oracle reads it
    if field.kind == "str":
        if field.name == "email":
            return f"contacto{row}@ejemplo.brisa.test"
        if field.name == "status":
            return ("NEW", "CONFIRMED", "SHIPPED", "INVOICED")[n % 4]
        return f"{WORDS[n % len(WORDS)][: field.length - 3]}{row:02d}"[: field.length]
    if field.kind == "int":
        return 1 + n % 500
    if field.kind == "dec":
        return Decimal(n % 100000) / Decimal(100) + Decimal(1)
    if field.kind == "date":
        return f"20{18 + n % 8:02d}-{1 + n % 12:02d}-{1 + n % 28:02d}"
    if field.kind == "bool":
        return n % 3 != 0
    raise ValueError(field.kind)


def row_name(chooser: Chooser, entity: Entity, row: int) -> str:
    """Name of a row: a person for customers, drivers and sales reps, and a made-up label for the rest."""
    n = chooser.number(f"name/{entity.name}/{row}")
    if entity.name in ("Customer", "Driver", "SalesRep"):
        return f"{FIRST_NAMES[n % len(FIRST_NAMES)]} {LAST_NAMES[(n // 7) % len(LAST_NAMES)]}"
    return f"{entity.name} {WORDS[n % len(WORDS)]} {row}"
