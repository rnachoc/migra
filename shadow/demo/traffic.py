"""Plays the clients of Brisa Pedidos: python traffic.py <base-url> <users-file> <seed> <requests>

It is not real traffic. It does what the clients of such an application do and a scenario of tests does not: several
people at the same time, the same few customers and products again and again, and forms that send an empty text for a
field that nobody filled in. The same seed gives the same requests. Standard library only.

Author: Ignacio Rodriguez Caro
"""

import base64
import json
import random
import sys
import urllib.error
import urllib.request
from collections import Counter
from collections.abc import Iterator
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

READERS = 3
# What each list of the application is called, and how its codes start.
LISTS = {
    "brands": "MAR",
    "categorys": "CAT",
    "credit-notes": "ABO",
    "customers": "CLI",
    "delivery-routes": "RUT",
    "payments": "PAG",
    "price-lists": "TAR",
    "products": "SKU",
    "promotions": "PRO",
    "return-notes": "DEV",
    "sales-orders": "PED",
    "sales-reps": "COM",
    "sales-zones": "ZON",
    "shipments": "ENV",
    "suppliers": "PRV",
    "vehicles": "VEH",
    "warehouses": "ALM",
}
POPULAR = ("sales-orders", "products", "customers", "price-lists")
FAMILIES = ("SOBRES", "PAPEL", "TINTA")
NAMES = ("Caja de sobres", "Papel reciclado", "Tóner negro", "Carpeta azul", "Bolígrafo")


class Client:
    """One person with a login."""

    def __init__(self, base_url: str, login: str) -> None:
        """Keep the address and the login, which is name:password."""
        self._base_url = base_url
        self._authorization = "Basic " + base64.b64encode(login.encode()).decode()

    def send(self, method: str, path: str, body: object = None) -> tuple[int, bytes]:
        """Send one request and return the status and the body."""
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode()
        request = urllib.request.Request(self._base_url + path, data=data, method=method)
        request.add_header("Authorization", self._authorization)
        request.add_header("Accept", "application/json, text/plain, */*")
        if data is not None:
            request.add_header("Content-Type", "application/json;charset=UTF-8")
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                return response.status, response.read()
        except urllib.error.HTTPError as error:
            return error.code, error.read()


def reads(chance: random.Random, count: int) -> Iterator[str]:
    """Return what somebody looks at: lists, searches and details, and most often the popular ones."""
    names = list(LISTS)
    for _ in range(count):
        name = chance.choice(POPULAR if chance.random() < 0.4 else names)
        # A few items get most of the visits.
        item = min(1 + int(chance.expovariate(0.3)), 12)
        yield chance.choice(
            (
                f"/api/{name}",
                f"/api/{name}/{item}",
                f"/api/{name}/{item}/",
                f"/api/{name}/code/{LISTS[name]}-{item:06d}",
                f"/api/{name}/export",
                f"/api/{name}/search?name={chance.choice(('a', 'Caja', 'papel', ''))}",
            )
        )


def product(chance: random.Random, number: int) -> dict[str, object]:
    """Return a product as the form of the office sends it. An empty field is an empty text."""
    return {
        "code": f"SKU-{number:06d}",
        "name": chance.choice(NAMES),
        "price": round(chance.uniform(1, 80), 2),
        "familyCode": chance.choice((*FAMILIES, "")),
        "unitsPerBox": chance.choice((1, 6, 12, 24)),
        "discontinued": False,
    }


def office(client: Client, seed: int, count: int) -> Counter[int]:
    """Play the one person who changes data: saves an item again, copies it, removes most copies, and adds products."""
    chance = random.Random(seed)
    statuses: Counter[int] = Counter()

    def send(method: str, path: str, body: object = None) -> tuple[int, bytes]:
        """Send a request and count its status."""
        status, answer = client.send(method, path, body)
        statuses[status] += 1
        return status, answer

    for number in range(count // 6):
        name = chance.choice(list(LISTS))
        path = f"/api/{name}/{chance.randint(1, 8)}"
        status, answer = send("GET", path)
        if status == 200:
            item = json.loads(answer)
            send("PUT", path, item)
            copy = {key: value for key, value in item.items() if key != "id"}
            status, answer = send("POST", f"/api/{name}", copy | {"code": f"{LISTS[name]}-{600_000 + number:06d}"})
            if status == 201 and chance.random() < 0.8:
                send("DELETE", f"/api/{name}/{json.loads(answer)['id']}")
        send("POST", "/api/products", product(chance, 500_000 + number))
    return statuses


def reader(client: Client, seed: int, count: int) -> Counter[int]:
    """Play a person who only looks."""
    return Counter(client.send("GET", path)[0] for path in reads(random.Random(seed), count))


def main(base_url: str, users: Path, seed: int, requests: int) -> None:
    """Let everybody work at the same time and print how often each status came back."""
    lines = users.read_text(encoding="iso-8859-1").splitlines()
    name, _, rest = next(line for line in lines if line.startswith("admin=")).partition("=")
    client = Client(base_url, f"{name}:{rest.split(',')[0].strip()}")
    share = requests // (READERS + 1)
    with ThreadPoolExecutor(READERS + 1) as pool:
        people = [pool.submit(office, client, seed, share)]
        people += [pool.submit(reader, client, seed + 1 + number, share) for number in range(READERS)]
        total = sum((person.result() for person in people), Counter())
    print(f"traffic: {sum(total.values())} requests, " + ", ".join(f"{n} with {s}" for s, n in sorted(total.items())))


if __name__ == "__main__":
    main(sys.argv[1], Path(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]))
