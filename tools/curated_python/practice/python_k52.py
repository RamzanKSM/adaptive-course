"""Тренировочный зачёт Python K52: задачи размера и вида зачёта — темы 1–52, с исключениями."""
from attestation.python_k52 import task, INHERIT

TASKS = []

# ───────── Расписание электричек: разбор "HH:MM", наследник-экспресс, генератор списка ─────────
S1 = '''class Train:
    def __init__(self, number, departure, minutes):
        try:
            hours, mins = departure.split(":")
            hours = int(hours)
            mins = int(mins)
        except ValueError:
            raise ValueError(f"Bad time for {number}")
        if hours > 23 or mins > 59:
            raise ValueError(f"Bad time for {number}")
        self.number = number
        self.start = hours * 60 + mins
        self.minutes = minutes

    def travel(self):
        return self.minutes

    def arrival(self):
        end = (self.start + self.travel()) % (24 * 60)
        return f"{end // 60:02d}:{end % 60:02d}"


class Express(Train):
    def travel(self):
        return super().travel() * 2 // 3


trains = []
for number, departure, minutes, express in timetable:
    try:
        if express:
            trains.append(Express(number, departure, minutes))
        else:
            trains.append(Train(number, departure, minutes))
    except ValueError as error:
        print(error)
for train in trains:
    print(f"{train.number} arrives at {train.arrival()}")
long_trips = [train.number for train in trains if train.travel() >= 60]
print(f"Long trips: {len(long_trips)}")
'''
TASKS.append(task(
    "py-practice52-trains", "Расписание электричек",
    ["timetable"],
    {"timetable": '[("6001", "08:15", 90, True), ("6002", "23:40", 45, False), ("6003", "9:5x", 30, False), ("6004", "25:00", 10, False)]'},
    [{"timetable": "[]"}, {"timetable": '[("7001", "00:00", 60, False), ("7002", "12:00", 89, True)]'},
     {"timetable": '[("7003", "10:60", 20, False), ("7004", "07:05", 59, False)]'}],
    'Посчитай время прибытия электричек и сколько из них проводят в пути час или больше.\n\nВ `timetable` каждая запись — кортеж `(номер поезда, отправление "ЧЧ:ММ", минут в пути по расписанию, экспресс ли)`. Диспетчер иногда ошибается во времени отправления. Поезд может прибыть после полуночи.',
    [
        'Создай класс `Train`. Конструктор `__init__(self, number, departure, minutes)` сохраняет номер в `self.number`, а минуты в пути — в `self.minutes`. Метод `travel()` возвращает `self.minutes`.',
        'В конструкторе раздели время отправления по двоеточию и переведи части через `int(...)`. Если строку не удалось разобрать, поймай `ValueError` и брось свой `ValueError` с сообщением `Bad time for <номер>`. То же сообщение нужно, если часов больше 23 или минут больше 59.',
        'Сохрани отправление в минутах от полуночи: `08:15` — это 495.',
        'Метод `arrival()` возвращает время прибытия строкой `ЧЧ:ММ`, часы и минуты всегда двумя цифрами. Две цифры с ведущим нулём даёт формат в f-строке: `f"{value:02d}"` превращает 5 в `05`. После полуночи счёт идёт заново: поезд из `23:40` с 45 минутами в пути прибывает в `00:25`.',
        'Создай наследника `Express`. Его `travel()` равен `super().travel() * 2 // 3`.',
        'Создай поезда по порядку, при ошибке выведи сообщение исключения. Затем выведи `<номер> arrives at <время>` для каждого поезда.',
        'Генератором списка выбери номера поездов, которые в пути 60 минут или больше, и выведи `Long trips: <сколько>`.',
    ],
    "Две цифры с ведущим нулём даёт f-строка `{value:02d}`; остаток от деления на 1440 возвращает время в пределы суток.",
    S1,
    [("экспресс едет по обычному времени", S1.replace("        return super().travel() * 2 // 3", "        return super().travel()")),
     ("сутки не переходят через полночь", S1.replace("end = (self.start + self.travel()) % (24 * 60)", "end = self.start + self.travel()"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Выбери поезда генератором списка.")],
))

# ───────── Кладовая кафе: исключение при нехватке, finally, атрибут класса ─────────
S2 = '''class Pantry:
    unit = "kg"

    def __init__(self):
        self.stock = {}

    def add(self, product, amount):
        self.stock[product] = self.stock.get(product, 0) + amount

    def take(self, product, amount):
        if self.stock.get(product, 0) < amount:
            raise ValueError(f"Not enough {product}")
        self.stock[product] -= amount


class ColdPantry(Pantry):
    unit = "kg (cold)"

    def take(self, product, amount):
        super().take(product, amount + 1)


if cold:
    pantry = ColdPantry()
else:
    pantry = Pantry()
done = 0
for action, product, amount in log:
    try:
        if action == "add":
            pantry.add(product, amount)
        else:
            pantry.take(product, amount)
    except ValueError as error:
        print(error)
    finally:
        done += 1
lines = [f"{product}: {pantry.stock[product]} {pantry.unit}" for product in sorted(pantry.stock)]
for line in lines:
    print(line)
print(f"Operations: {done}")
'''
TASKS.append(task(
    "py-practice52-pantry", "Кладовая кафе",
    ["cold", "log"],
    {"cold": "False", "log": '[("add", "rice", 5), ("take", "rice", 2), ("take", "fish", 1), ("add", "beans", 3), ("take", "rice", 4)]'},
    [{"cold": "True", "log": '[("add", "rice", 5), ("take", "rice", 2), ("take", "fish", 1), ("add", "beans", 3), ("take", "rice", 4)]'},
     {"cold": "False", "log": "[]"}, {"cold": "True", "log": '[("add", "milk", 2), ("take", "milk", 1)]'}],
    'Проведи записи журнала кладовой и покажи остаток каждого продукта.\n\nВ `log` записи идут по порядку, каждая — кортеж `(действие, продукт, килограммы)`. Действие `"add"` значит, что продукт привезли, `"take"` — что его взяли. `cold` равно `True`, если это холодильная камера: там при каждом заборе ещё 1 кг уходит на потери.',
    [
        'Создай класс `Pantry` с атрибутом класса `unit = "kg"`. Конструктор `__init__(self)` задаёт пустой словарь остатков `self.stock = {}`.',
        'Метод `add(product, amount)` прибавляет килограммы к остатку продукта в `self.stock`.',
        'Метод `take(product, amount)` бросает `ValueError` с сообщением `Not enough <продукт>`, если продукта меньше, чем нужно взять. Иначе он вычитает килограммы.',
        'Создай наследника `ColdPantry` с атрибутом класса `unit = "kg (cold)"`. Его `take` забирает на 1 кг больше: вызови `super().take(product, amount + 1)`. Если с учётом потерь продукта не хватает, забор не проходит.',
        'Обработай журнал по порядку и при ошибке выведи сообщение исключения. Все записи, успешные и неудачные, считай в блоке `finally`.',
        'Генератором списка собери строки `<продукт>: <остаток> <unit>` по алфавиту продуктов и выведи их по одной. Последней строкой выведи `Operations: <число записей>`.',
    ],
    "`self.stock.get(product, 0)` даёт 0 для продукта, которого ещё не было.",
    S2,
    [("потери не учитываются", S2.replace("        super().take(product, amount + 1)", "        super().take(product, amount)")),
     ("считаются только успешные записи", S2.replace("    finally:\n        done += 1\n", "").replace("            pantry.take(product, amount)\n", "            pantry.take(product, amount)\n        done += 1\n"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Собери строки остатков генератором списка."),
     ("classattr:Pantry:unit", "Запиши unit непосредственно в теле класса Pantry.")],
    constructs=("class", "for", "try", "finally"),
))
