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
    "В `timetable` — кортежи `(номер поезда, отправление \"ЧЧ:ММ\", минут в пути по расписанию, экспресс ли)`. Диспетчер иногда ошибается во времени отправления.",
    ["Создай класс `Train`: конструктор делит время по двоеточию и переводит части `int(...)`; если часов больше 23 или минут больше 59, бросает "
     "`ValueError` с сообщением `Bad time for <номер>`; то же сообщение — если строку не удалось разобрать (поймай `ValueError` от `int` и брось своё). "
     "Храни номер, отправление в минутах от полуночи и время в пути.",
     "Метод `travel()` возвращает минуты в пути, метод `arrival()` — время прибытия строкой `ЧЧ:ММ` (после полуночи счёт идёт заново).",
     "Создай наследника `Express`: его `travel()` равен `super().travel() * 2 // 3`.",
     "Создай поезда по порядку; при ошибке выведи сообщение исключения. Затем выведи `<номер> arrives at <время>` для каждого поезда.",
     "Генератором списка выбери номера поездов, которые в пути не меньше 60 минут, и выведи `Long trips: <сколько>`."],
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
left = {product: pantry.stock[product] for product in sorted(pantry.stock)}
for product in left:
    print(f"{product}: {left[product]} {pantry.unit}")
print(f"Operations: {done}")
'''
TASKS.append(task(
    "py-practice52-pantry", "Кладовая кафе",
    ["cold", "log"],
    {"cold": "False", "log": '[("add", "rice", 5), ("take", "rice", 2), ("take", "fish", 1), ("add", "beans", 3), ("take", "rice", 4)]'},
    [{"cold": "True", "log": '[("add", "rice", 5), ("take", "rice", 2), ("take", "fish", 1), ("add", "beans", 3), ("take", "rice", 4)]'},
     {"cold": "False", "log": "[]"}, {"cold": "True", "log": '[("add", "milk", 2), ("take", "milk", 1)]'}],
    "Повар ведёт журнал кладовой: `log` — записи по порядку, кортежи `(действие, продукт, килограммы)`: `\"add\"` — привезли, `\"take\"` — взяли. "
    "`cold` — холодильная ли это камера: там при каждом заборе 1 кг уходит на потери.",
    ["Создай класс `Pantry` с атрибутом класса `unit = \"kg\"` и словарём остатков в объекте. Метод `add(product, amount)` прибавляет, "
     "`take(product, amount)` бросает `ValueError` с сообщением `Not enough <продукт>`, если продукта меньше, иначе вычитает.",
     "Создай наследника `ColdPantry` с атрибутом класса `unit = \"kg (cold)\"`; его `take` забирает на 1 кг больше — через `super().take(...)`.",
     "Обработай журнал: ошибку выведи сообщением исключения, число записей считай в блоке `finally`.",
     "Генератором словаря собери остатки по алфавиту продуктов и выведи `<продукт>: <остаток> <unit>`, затем `Operations: <число>`."],
    "`self.stock.get(product, 0)` даёт 0 для продукта, которого ещё не было.",
    S2,
    [("потери не учитываются", S2.replace("        super().take(product, amount + 1)", "        super().take(product, amount)")),
     ("считаются только успешные записи", S2.replace("    finally:\n        done += 1\n", "").replace("            pantry.take(product, amount)\n", "            pantry.take(product, amount)\n        done += 1\n"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("DictComp", "Собери остатки генератором словаря."),
     ("classattr:Pantry:unit", "Запиши unit непосредственно в теле класса Pantry.")],
    constructs=("class", "for", "try", "finally"),
))
