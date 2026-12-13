"""Тренировочная аттестация Python K47 (вариант 14 декабря): задачи размера и вида настоящей — темы 1–47."""
from attestation.python_k47 import task, SUPER

TASKS = []

# ───────── Велопарковка: атрибут класса, наследник, словарь стоек, множество ─────────
S1 = '''class Rack:
    capacity = 3

    def __init__(self, name):
        self.name = name
        self.bikes = []

    def park(self, bike):
        if len(self.bikes) >= self.capacity:
            return False
        self.bikes.append(bike)
        return True


class BigRack(Rack):
    capacity = 5

    def park(self, bike):
        if bike in self.bikes:
            return False
        return super().park(bike)


racks = {}
for name, big in places:
    if big:
        racks[name] = BigRack(name)
    else:
        racks[name] = Rack(name)
refused = set()
for bike, name in arrivals:
    if racks[name].park(bike):
        print(f"{bike} at {name}")
    else:
        refused.add(bike)
        print(f"{bike} refused at {name}")
for name in racks:
    print(f"{name}: {len(racks[name].bikes)}/{racks[name].capacity}")
print(f"Refused bikes: {len(refused)}")
'''
TASKS.append(task(
    "py-practice47-bike-racks", "Велопарковка",
    ["places", "arrivals"],
    {"places": '[("Gate", False), ("Mall", True)]',
     "arrivals": '[("b1", "Gate"), ("b2", "Gate"), ("b3", "Gate"), ("b4", "Gate"), ("b5", "Mall"), ("b5", "Mall"), ("b4", "Gate")]'},
    [{"places": '[("Park", True)]', "arrivals": "[]"}, {"places": '[("A", False)]', "arrivals": '[("x", "A"), ("x", "A")]'},
     {"places": '[("B", True)]', "arrivals": '[("p", "B"), ("q", "B"), ("r", "B"), ("s", "B"), ("t", "B"), ("u", "B")]'}],
    "У стоек велопарковки `places` — кортежи `(название, большая ли стойка)`, названия не повторяются. В `arrivals` — велосипеды по порядку, "
    "кортежи `(велосипед, стойка)`; стойка всегда из `places`.",
    ["Создай класс `Rack` с атрибутом класса `capacity = 3`. Объект хранит название и список велосипедов. Метод `park(bike)` возвращает `False`, "
     "если мест нет, иначе ставит велосипед и возвращает `True`.",
     "Создай наследника `BigRack` с атрибутом класса `capacity = 5`; его `park` не ставит велосипед, который уже стоит на этой стойке, а в остальном "
     "вызывает родительский метод через `super()`.",
     "Собери словарь `название → стойка` нужного класса. Для каждого велосипеда выведи `<велосипед> at <стойка>` или `<велосипед> refused at <стойка>`, "
     "отказы запоминай во множестве.",
     "Выведи стойки в порядке `places` строками `<название>: <занято>/<мест>`, затем `Refused bikes: ` и число разных велосипедов с отказом."],
    "`self.capacity` найдёт атрибут класса той стойки, которая создана.",
    S1,
    [("большая стойка вмещает 3", S1.replace("class BigRack(Rack):\n    capacity = 5\n", "class BigRack(Rack):\n")),
     ("отказы считаются с повторами", S1.replace("refused = set()", "refused = []").replace("refused.add(bike)", "refused.append(bike)"))],
    [SUPER, ("classattr:Rack:capacity", "Запиши capacity непосредственно в теле класса Rack."), ("collection:dict", "Храни стойки в словаре."),
     ("collection:set", "Велосипеды с отказом собери во множество.")],
))

# ───────── Посылки в пункте выдачи: property срока, наследник, словарь по клиентам ─────────
S2 = '''class Parcel:
    def __init__(self, owner, days):
        self.owner = owner
        self.days = days

    @property
    def overdue(self):
        return self.days > self.limit()

    def limit(self):
        return 7


class PremiumParcel(Parcel):
    def limit(self):
        return super().limit() * 2


by_owner = {}
for owner, days, premium in parcels:
    if premium:
        parcel = PremiumParcel(owner, days)
    else:
        parcel = Parcel(owner, days)
    if owner not in by_owner:
        by_owner[owner] = []
    by_owner[owner].append(parcel)
returned = 0
for owner in by_owner:
    late = 0
    for parcel in by_owner[owner]:
        if parcel.overdue:
            late += 1
    returned += late
    print(f"{owner}: {len(by_owner[owner])} parcels, {late} overdue")
print(f"To return: {returned}")
'''
TASKS.append(task(
    "py-practice47-pickup", "Пункт выдачи посылок",
    ["parcels"],
    {"parcels": '[("Ann", 3, False), ("Bob", 9, True), ("Ann", 8, False), ("Cid", 15, True), ("Bob", 7, False)]'},
    [{"parcels": "[]"}, {"parcels": '[("Dan", 14, True), ("Dan", 15, True)]'}, {"parcels": '[("Eva", 7, False), ("Fay", 0, False)]'}],
    "Пункт выдачи проверяет посылки на полке: в `parcels` кортежи `(клиент, дней на полке, премиальная ли доставка)`.",
    ["Создай класс `Parcel` с клиентом и днями на полке. Метод `limit()` возвращает 7 — сколько дней посылка хранится. Свойство `overdue` через "
     "`@property` равно `True`, если дней больше `limit()`.",
     "Создай наследника `PremiumParcel`: его `limit()` вдвое больше родительского (через `super()`).",
     "Собери посылки в словарь `клиент → список посылок` в порядке первого появления клиента.",
     "Для каждого клиента выведи `<клиент>: <посылок> parcels, <просрочено> overdue`, затем `To return: ` и общее число просроченных посылок."],
    "Свойство читается без скобок: `parcel.overdue`. Внутри оно вызывает `self.limit()` — у премиальной посылки сработает её вариант.",
    S2,
    [("премиальная хранится 7 дней", S2.replace("        return super().limit() * 2", "        return super().limit()")),
     ("просрочка с последнего дня хранения", S2.replace("return self.days > self.limit()", "return self.days >= self.limit()"))],
    [SUPER, ("re:@property", "Сделай overdue свойством через @property."), ("collection:dict", "Сгруппируй посылки в словаре по клиентам.")],
))
