"""Зачёт Python K52: одна задача по всему курсу (темы 1–52, до raise).

Каждый сюжет требует своего класса с наследником (переопределение, в большинстве — super()), коллекции, генератора
списка/словаря, f-строк и обработки исключений (try/except, raise); по сюжетам распределены атрибуты класса,
property, finally, кортежи, множества, утиная типизация, методы строк; в двух сюжетах — отдельный except KeyError. Структуры сюжетов различаются.
"""
import first_steps
from build import OutputTask

INHERIT = ("re:class\\s+\\w+\\s*\\(\\s*[A-Za-z_]\\w*\\s*\\)\\s*:", "Создай класс-наследник: class Child(Parent):")
BASE = [("ClassDef", "Опиши классы из условия."), ("Try", "Обработай ошибки блоком try/except."),
        ("Raise", "Сообщай об ошибке в данных инструкцией raise."), ("JoinedStr", "Строки вывода собери f-строками.")]


def task(slug, title, given, sample, hidden, intro, steps, hint, solution, wrong, extra, constructs=("class", "for", "try")):
    esc = lambda text: text.replace("{", "{{").replace("}", "}}")  # тексты — шаблоны str.format, значений в них нет
    intro, steps, hint = esc(intro), [esc(x) for x in steps], esc(hint)
    return OutputTask(skill="PY_RAISE_BASIC", difficulty=3, slug=slug, title=title, given=given, variants=[sample],
                      hidden=hidden, intro=intro, steps=steps, hint=hint, solution=solution, wrong=wrong,
                      constructs=list(constructs), must_use=BASE + extra, first_check=first_steps.PYTHON.get(slug, ""))


TASKS = []

# ───────── 1. Библиотека: атрибут класса, super(), генератор списка ─────────
S1 = '''class Loan:
    daily_fine = 10

    def __init__(self, title, days_late):
        if days_late < 0:
            raise ValueError(f"Bad days: {title}")
        self.title = title
        self.days_late = days_late

    def fine(self):
        return self.days_late * Loan.daily_fine


class RareLoan(Loan):
    def fine(self):
        return super().fine() * 3


accepted = []
for title, days, rare in loans:
    try:
        if rare:
            accepted.append(RareLoan(title, days))
        else:
            accepted.append(Loan(title, days))
    except ValueError as error:
        print(error)
for loan in accepted:
    print(f"{loan.title}: {loan.fine()}")
fines = [loan.fine() for loan in accepted if loan.fine() > 0]
print(f"Fined: {len(fines)}, total: {sum(fines)}")
'''
TASKS.append(task(
    "py-zach52-library", "Штрафы библиотеки",
    ["loans"],
    {"loans": '[("Dune", 2, False), ("Atlas", 1, True), ("Emma", -3, False), ("Ulysses", 0, True)]'},
    [{"loans": "[]"}, {"loans": '[("Odyssey", -1, True)]'},
     {"loans": '[("Faust", 5, True), ("Iliad", 4, False)]'}, {"loans": '[("Coraline", 0, False), ("Holes", 7, False)]'}],
    'Посчитай штрафы за просроченные книги. Сначала выведи штраф по каждой принятой записи, затем сколько книг оштрафовано и общую сумму штрафов.\n\nВ `loans` каждая запись — кортеж `(название, дней просрочки, редкая ли книга)`. Ноль дней значит, что книгу сдали вовремя. Библиотекарь иногда ошибается и вводит отрицательное число дней.',
    [
        'Создай класс `Loan`. Конструктор `__init__(self, title, days_late)` сохраняет название в `self.title`, а число дней просрочки — в `self.days_late`.',
        'Добавь в класс `Loan` атрибут класса `daily_fine = 10` — штраф за один день. Если дней меньше нуля, конструктор бросает `ValueError` с сообщением `Bad days: <название>`.',
        'Метод `fine()` возвращает дни просрочки, умноженные на `Loan.daily_fine`. Например, за 2 дня штраф 20.',
        'Создай наследника `RareLoan`. Его `fine()` втрое больше обычного: умножь на 3 результат `super().fine()`.',
        'Создай объекты по порядку записей: для редкой книги — `RareLoan`, для остальных — `Loan`. Если конструктор бросил исключение, выведи его сообщение. Затем для каждой принятой книги выведи `<название>: <штраф>`.',
        'Генератором списка собери штрафы больше нуля. Выведи `Fined: <сколько таких штрафов>, total: <их сумма>`.',
    ],
    "Кортеж из трёх элементов можно разобрать прямо в заголовке цикла: `for title, days, rare in loans:`.",
    S1,
    [("редкая книга без утроения", S1.replace("return super().fine() * 3", "return super().fine()")),
     ("отрицательные дни не проверяются", S1.replace('        if days_late < 0:\n            raise ValueError(f"Bad days: {title}")\n', "")),
     ("в отбор попадают нулевые штрафы", S1.replace(" if loan.fine() > 0]", "]"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Собери штрафы генератором списка."),
     ("classattr:Loan:daily_fine", "Запиши daily_fine непосредственно в теле класса Loan.")],
))

# ───────── 2. Метеостанция: property с проверкой, наследник с пересчётом, словарь списков, finally ─────────
S2 = '''class Reading:
    def __init__(self, city, value):
        self.city = city
        self.value = value

    def celsius(self):
        return self.value

    def check(self):
        if self.celsius() < -90 or self.celsius() > 60:
            raise ValueError(f"Impossible value in {self.city}")


class FahrenheitReading(Reading):
    def celsius(self):
        return (self.value - 32) * 5 // 9


by_city = {}
checked = 0
for city, value, unit in readings:
    try:
        if unit == "F":
            reading = FahrenheitReading(city, value)
        else:
            reading = Reading(city, value)
        reading.check()
        if city not in by_city:
            by_city[city] = []
        by_city[city].append(reading.celsius())
    except ValueError as error:
        print(error)
    finally:
        checked += 1
print(f"Checked: {checked}")
for city in by_city:
    values = by_city[city]
    print(f"{city}: min {min(values)}, max {max(values)}")
'''
TASKS.append(task(
    "py-zach52-weather", "Метеостанция",
    ["readings"],
    {"readings": '[("Oslo", -5, "C"), ("Rome", 77, "F"), ("Oslo", 3, "C"), ("Rome", 500, "F"), ("Oslo", 14, "F")]'},
    [{"readings": "[]"}, {"readings": '[("Lima", 61, "C"), ("Lima", 60, "C")]'},
     {"readings": '[("Baku", -130, "F"), ("Baku", -90, "C"), ("Pisa", 212, "F")]'},
     {"readings": '[("Kyiv", 0, "C"), ("Riga", 32, "F"), ("Kyiv", -1, "C")]'}],
    'Обработай замеры температуры от станций. Покажи, сколько замеров проверено, и для каждого города наименьшую и наибольшую температуру по Цельсию.\n\nВ `readings` каждый замер — кортеж `(город, значение, шкала)`. Шкала `"C"` означает градусы Цельсия, `"F"` — Фаренгейта. Значения целые. На Земле температура бывает от -90 до 60 °C включительно, всё остальное — сбой датчика.',
    [
        'Создай класс `Reading`. Конструктор `__init__(self, city, value)` сохраняет город в `self.city`, а значение — в `self.value`. Метод `celsius()` возвращает `self.value`.',
        'Создай наследника `FahrenheitReading` и переопредели `celsius()`: верни `(self.value - 32) * 5 // 9`. Например, 77 °F — это 25 °C.',
        'Добавь в `Reading` метод `check()`. Он берёт температуру через `self.celsius()` и бросает `ValueError` с сообщением `Impossible value in <город>`, если она меньше -90 или больше 60.',
        'Для каждого замера создай объект нужного класса и вызови `check()`. Если `check()` бросил исключение, выведи его сообщение: такой замер в отчёт не попадает. Для верного замера добавь `celsius()` в список своего города в словаре.',
        'Все замеры, верные и неверные, считай в блоке `finally`. После обработки выведи `Checked: <число>`.',
        'Затем выведи `<город>: min <наименьшая>, max <наибольшая>` для каждого города в порядке его первого верного замера.',
    ],
    "`check()` написан только в `Reading`, но вызывает `self.celsius()` — у замера по Фаренгейту сработает его вариант.",
    S2,
    [("граница 60 градусов не принимается", S2.replace("self.celsius() > 60", "self.celsius() >= 60")),
     ("Фаренгейт не пересчитывается", S2.replace("        return (self.value - 32) * 5 // 9", "        return self.value")),
     ("обработанными считаются только верные", S2.replace("    finally:\n        checked += 1\n", "").replace("        by_city[city].append(reading.celsius())\n", "        by_city[city].append(reading.celsius())\n        checked += 1\n"))],
    [INHERIT, ("re:def\\s+check\\s*\\(", "Проверку температуры напиши в методе check().")],
    constructs=("class", "for", "try", "finally"),
))

# ───────── 3. Интернет-магазин: property количества, super(), генератор словаря ─────────
S3 = '''class Item:
    def __init__(self, name, price, qty):
        self.name = name
        self.price = price
        self.qty = qty

    @property
    def qty(self):
        return self._qty

    @qty.setter
    def qty(self, value):
        if value <= 0:
            raise ValueError(f"Bad quantity for {self.name}")
        self._qty = value

    def total(self):
        return self.price * self.qty


class SaleItem(Item):
    def total(self):
        return super().total() * 80 // 100


items = []
for name, price, qty in cart:
    try:
        if name in sale:
            items.append(SaleItem(name, price, qty))
        else:
            items.append(Item(name, price, qty))
    except ValueError as error:
        print(error)
for item in items:
    print(f"{item.name}: {item.total()}")
totals = [item.total() for item in items]
amount = sum(totals)
print(f"Sum: {amount}")
if amount >= 3000:
    print("Free delivery")
else:
    print("Delivery: 300")
'''
TASKS.append(task(
    "py-zach52-shop", "Корзина магазина",
    ["cart", "sale"],
    {"cart": '[("lamp", 1200, 2), ("mug", 300, 0), ("rug", 900, 1)]', "sale": '{"rug", "vase"}'},
    [{"cart": "[]", "sale": "set()"}, {"cart": '[("vase", 5000, 1)]', "sale": '{"vase"}'},
     {"cart": '[("pen", 50, -1), ("ink", 70, 3)]', "sale": "set()"},
     {"cart": '[("desk", 2500, 1), ("lamp", 625, 1)]', "sale": '{"lamp"}'}],
    'Посчитай стоимость корзины интернет-магазина и стоимость доставки.\n\nВ `cart` каждая позиция — кортеж `(товар, цена, количество)`, названия товаров не повторяются. Во множестве `sale` перечислены товары со скидкой 20%. Количество иногда вводят неверно: ноль или меньше. Такая позиция в заказ не попадает.',
    [
        'Создай класс `Item`. Конструктор `__init__(self, name, price, qty)` сохраняет название, цену и количество в `self.name`, `self.price` и `self.qty`.',
        'Сделай количество свойством `qty` через `@property` с сеттером. Сеттер бросает `ValueError` с сообщением `Bad quantity for <товар>`, если количество меньше 1. Строка `self.qty = qty` в конструкторе тоже пройдёт через сеттер.',
        'Метод `total()` возвращает цену, умноженную на количество.',
        'Создай наследника `SaleItem`. Его `total()` возвращает `super().total() * 80 // 100`. Например, товар за 625 рублей со скидкой стоит 500.',
        'Создай объекты в порядке корзины: товар из `sale` — `SaleItem`, остальные — `Item`. Если создание не удалось, выведи сообщение исключения.',
        'Для каждой принятой позиции выведи `<товар>: <сумма>`. Генератором списка собери суммы всех принятых позиций и выведи `Sum: <итого>`.',
        'Если итог 3000 рублей или больше, выведи `Free delivery`, иначе `Delivery: 300`.',
    ],
    "Проверка в сеттере срабатывает уже в конструкторе при `self.qty = qty`. Проверять товар на скидку удобно через `in` по множеству.",
    S3,
    [("скидка не применяется", S3.replace("return super().total() * 80 // 100", "return super().total()")),
     ("порог бесплатной доставки без равенства", S3.replace("amount >= 3000", "amount > 3000")),
     ("нулевое количество принимается", S3.replace("if value <= 0:", "if value < 0:"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("re:@property", "Сделай qty свойством через @property."),
     ("ListComp", "Собери суммы позиций генератором списка.")],
))

# ───────── 4. Транспортные карты: атрибут класса, переопределённый тариф, словарь карт ─────────
S4 = '''class Card:
    fare = 50

    def __init__(self, number):
        self.number = number
        self.balance = 0

    def price(self):
        return Card.fare

    def top_up(self, amount):
        self.balance += amount

    def ride(self):
        if self.balance < self.price():
            raise ValueError(f"Card {self.number}: not enough money")
        self.balance -= self.price()


class StudentCard(Card):
    def price(self):
        return super().price() // 2


cards = {}
for number in students:
    cards[number] = StudentCard(number)
for action, number, amount in events:
    try:
        if action == "top":
            if number not in cards:
                cards[number] = Card(number)
            cards[number].top_up(amount)
        else:
            card = cards[number]
            card.ride()
            print(f"Card {number}: ride, left {card.balance}")
    except KeyError:
        print(f"Card {number}: unknown")
    except ValueError as error:
        print(error)
balances = [f"{number}={cards[number].balance}" for number in sorted(cards)]
print("Balances: " + ", ".join(balances))
'''
TASKS.append(task(
    "py-zach52-transport", "Транспортные карты",
    ["students", "events"],
    {"students": '{"S2"}', "events": '[("top", "A1", 120), ("ride", "A1", 0), ("ride", "Z5", 0), ("ride", "S2", 0), ("top", "S2", 30), ("ride", "S2", 0), ("ride", "A1", 0), ("ride", "A1", 0)]'},
    [{"students": '{"Q1"}', "events": "[]"}, {"students": '{"S1", "S9"}', "events": '[("ride", "S1", 0)]'},
     {"students": "set()", "events": '[("top", "B5", 50), ("ride", "B5", 0), ("ride", "B5", 0)]'},
     {"students": '{"C3"}', "events": '[("top", "C3", 25), ("ride", "C3", 0), ("top", "D4", 10)]'},
     {"students": "set()", "events": '[("ride", "N1", 0), ("top", "N1", 60), ("ride", "N1", 0)]'}],
    'Обработай события турникетов и покажи баланс каждой транспортной карты.\n\nВ `events` каждое событие — кортеж `(действие, номер карты, сумма)`. Действие `"top"` пополняет карту на сумму, `"ride"` — поездка, сумма у неё 0. Во множестве `students` перечислены номера студенческих карт. Обычная карта появляется при первом пополнении, а поездка по карте, которой ещё нет, — ошибка. Все карты сначала пустые.',
    [
        'Создай класс `Card`. Конструктор `__init__(self, number)` сохраняет номер карты в `self.number` и задаёт `self.balance = 0`.',
        'Добавь в класс `Card` атрибут класса `fare = 50` — цена поездки.',
        'Метод `price()` возвращает `Card.fare`. Метод `top_up(amount)` пополняет баланс. Метод `ride()` списывает `price()`, а если денег не хватает, бросает `ValueError` с сообщением `Card <номер>: not enough money` и баланс не меняет.',
        'Создай наследника `StudentCard`. Его `price()` вдвое меньше: `super().price() // 2`, то есть 25 рублей.',
        'Храни карты в словаре по номеру. Сначала создай `StudentCard` для каждого номера из `students`. Обычную `Card` создай при первом пополнении номера, которого ещё нет в словаре.',
        'Обработай события по порядку. Для поездки бери карту из словаря как `cards[number]`. Если такой карты нет, Python бросит `KeyError`: поймай его отдельным `except KeyError` и выведи `Card <номер>: unknown`.',
        'После успешной поездки выведи `Card <номер>: ride, left <баланс>`. Ошибку `ValueError` из `ride()` поймай в своём `except` и выведи её сообщение. После пополнения ничего не выводи.',
        'Генератором списка собери строки `<номер>=<баланс>` для всех карт по возрастанию номера. Выведи `Balances: ` и эти строки через запятую с пробелом.',
    ],
    "`sorted(cards)` перебирает ключи словаря по алфавиту, а `\", \".join(...)` склеивает список строк.",
    S4,
    [("студенческая карта по полному тарифу", S4.replace("return super().price() // 2", "return super().price()")),
     ("поездка в долг", S4.replace("if self.balance < self.price():", "if self.balance < 0:")),
     ("балансы без сортировки", S4.replace("for number in sorted(cards)]", "for number in cards]")),
     ("неизвестная карта создаётся при поездке", S4.replace("            card = cards[number]\n", "            if number not in cards:\n                cards[number] = Card(number)\n            card = cards[number]\n"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Собери строки балансов генератором списка."),
     ("classattr:Card:fare", "Запиши fare непосредственно в теле класса Card."), ("re:except\\s+KeyError", "Неизвестную карту обработай отдельным except KeyError.")],
))

# ───────── 5. Олимпиада: утиная типизация проверяющих, разбор строки, множество оценок ─────────
S5 = '''class Judge:
    def grade(self, score):
        if score < 0 or score > 100:
            raise ValueError(f"Bad score: {score}")
        if score >= 85:
            return 5
        if score >= 70:
            return 4
        if score >= 50:
            return 3
        return 2


class StrictJudge(Judge):
    def grade(self, score):
        result = super().grade(score)
        if result == 5 and score < 95:
            return 4
        return result


class Robot:
    def grade(self, score):
        if score < 0 or score > 100:
            raise ValueError(f"Bad score: {score}")
        return 5 if score == 100 else 2


judges = {"kind": Judge(), "strict": StrictJudge(), "robot": Robot()}
grades = {}
for line in results:
    name, text = line.split(":")
    name = name.strip()
    try:
        score = int(text)
    except ValueError:
        print(f"{name}: not a number")
        continue
    try:
        grades[name] = judges[judge].grade(score)
    except ValueError as error:
        print(f"{name}: {error}")
for name in grades:
    print(f"{name} -> {grades[name]}")
print(f"Different grades: {len(set(grades.values()))}")
'''
TASKS.append(task(
    "py-zach52-olympiad", "Олимпиада по информатике",
    ["judge", "results"],
    {"judge": '"strict"', "results": '["Ann: 90", "Bob: 97", "Cid: x7", "Dan: 120", "Eva: 55"]'},
    [{"judge": '"kind"', "results": "[]"}, {"judge": '"robot"', "results": '["Kim: 100", "Lev: 99"]'},
     {"judge": '"kind"', "results": '["Ola: 85", "Pat: 84", "Ray: 50", "Sid: 49"]'},
     {"judge": '"strict"', "results": '["Tom: 95", "Uma: -1"]'}],
    'Выставь оценки участникам олимпиады и посчитай, сколько разных оценок получилось.\n\nВ `results` каждая строка имеет вид `"Имя: баллы"`, имена не повторяются. В баллах бывают опечатки: не число или число вне диапазона от 0 до 100. В `judge` указано, кто проверяет работы: `"kind"`, `"strict"` или `"robot"`.',
    [
        'Создай класс `Judge` с методом `grade(score)`. Он возвращает 5 от 85 баллов, 4 от 70, 3 от 50 и 2 за меньший результат.',
        'Добавь в начало `grade` проверку: если баллов меньше 0 или больше 100, метод бросает `ValueError` с сообщением `Bad score: <баллы>`.',
        'Создай наследника `StrictJudge`. Получи обычную оценку через `super().grade(score)`. Пятёрку оставь только от 95 баллов, а при 85–94 баллах поставь 4.',
        'Создай класс `Robot` без наследования, но тоже с методом `grade(score)`. Он делает ту же проверку диапазона, ставит 5 только за 100 баллов, а за всё остальное — 2.',
        'Положи по одному проверяющему в словарь с ключами `"kind"`, `"strict"` и `"robot"` и выбери проверяющего по `judge`.',
        'Каждую строку раздели по двоеточию, у имени убери пробелы по краям, баллы переведи через `int(...)`. Если перевод бросил `ValueError`, выведи `<имя>: not a number` и переходи к следующей строке. Ошибку диапазона из `grade` поймай и выведи `<имя>: <сообщение исключения>`.',
        'Выведи `<имя> -> <оценка>` для всех оценённых участников в порядке строк. Последней строкой выведи `Different grades: <число разных оценок>` — посчитай его через множество.',
    ],
    "Объекту из словаря неважно, наследник он `Judge` или нет: достаточно, что у него есть метод `grade` — это утиная типизация.",
    S5,
    [("строгий судья ставит 5 с 85", S5.replace("if result == 5 and score < 95:", "if result == 5 and score < 85:")),
     ("опечатка считается нулём баллов", S5.replace("        score = int(text)\n    except ValueError:\n        print(f\"{name}: not a number\")\n        continue\n", "        score = int(text) if text.strip().isdigit() else 0\n    except ValueError:\n        continue\n")),
     ("разные оценки без множества", S5.replace("len(set(grades.values()))", "len(grades)"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("re:set\\(", "Число разных оценок посчитай через множество set().")],
))

# ───────── 6. Зоопарк: два наследника, словарь сумм, сортировка, кортежи ─────────
S6 = '''class Animal:
    def __init__(self, name, weight):
        if weight <= 0:
            raise ValueError(f"{name}: bad weight")
        self.name = name
        self.weight = weight

    def food(self):
        return self.weight // 20

    def kind(self):
        return "other"


class Herbivore(Animal):
    def food(self):
        return super().food() + 2

    def kind(self):
        return "plants"


class Predator(Animal):
    def food(self):
        return self.weight // 10

    def kind(self):
        return "meat"


per_kind = {}
for name, weight, diet in animals:
    try:
        if diet == "plants":
            animal = Herbivore(name, weight)
        elif diet == "meat":
            animal = Predator(name, weight)
        else:
            animal = Animal(name, weight)
        per_kind[animal.kind()] = per_kind.get(animal.kind(), 0) + animal.food()
        print(f"{animal.name}: {animal.food()} kg")
    except ValueError as error:
        print(error)
for kind in sorted(per_kind):
    print(f"{kind}: {per_kind[kind]} kg")
heavy = [kind for kind in per_kind if per_kind[kind] >= 10]
print(f"Heavy: {len(heavy)}")
'''
TASKS.append(task(
    "py-zach52-zoo", "Корм в зоопарке",
    ["animals"],
    {"animals": '[("Zebra", 300, "plants"), ("Lion", 190, "meat"), ("Parrot", 0, "other"), ("Goat", 40, "plants"), ("Owl", 60, "other")]'},
    [{"animals": "[]"}, {"animals": '[("Tiger", 220, "meat"), ("Wolf", -5, "meat")]'},
     {"animals": '[("Hippo", 1500, "plants"), ("Crow", 19, "other")]'},
     {"animals": '[("Lynx", 100, "meat"), ("Deer", 100, "plants"), ("Bat", 1, "other")]'}],
    'Составь дневную норму корма для зоопарка: сколько нужно каждому животному и сколько всего уходит на каждый вид питания.\n\nВ `animals` каждая запись — кортеж `(кличка, вес в кг, питание)`. Питание бывает `"plants"`, `"meat"` или `"other"`. Вес иногда записывают с ошибкой: ноль или меньше.',
    [
        'Создай класс `Animal`. Конструктор `__init__(self, name, weight)` сохраняет кличку в `self.name`, а вес — в `self.weight`.',
        'Если вес меньше 1, конструктор бросает `ValueError` с сообщением `<кличка>: bad weight`.',
        'Метод `food()` в `Animal` возвращает `weight // 20`, метод `kind()` — строку `"other"`.',
        'Создай наследника `Herbivore`. Его `food()` на 2 кг больше родительского — вызови `super().food()`. Его `kind()` возвращает `"plants"`. Например, козе весом 40 кг нужно 4 кг.',
        'Создай наследника `Predator`. Его `food()` возвращает `weight // 10`, а `kind()` — `"meat"`.',
        'Для каждого животного создай объект нужного класса и выведи `<кличка>: <корм> kg`. При ошибке выведи сообщение исключения. Сумму корма по результату `kind()` копи в словаре.',
        'Выведи `<вид>: <сумма> kg` для каждого вида в алфавитном порядке. Генератором списка выбери виды, которым нужно 10 кг или больше, и выведи `Heavy: <сколько таких видов>`.',
    ],
    "`sorted(per_kind)` даёт ключи по алфавиту, а `dict.get(key, 0)` возвращает 0 для ещё не встреченного ключа.",
    S6,
    [("травоядным не добавлены 2 кг", S6.replace("return super().food() + 2", "return super().food()")),
     ("виды в порядке появления", S6.replace("for kind in sorted(per_kind):", "for kind in per_kind:")),
     ("порог тяжёлых без равенства", S6.replace("per_kind[kind] >= 10]", "per_kind[kind] > 10]"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Выбери виды генератором списка.")],
))

# ───────── 7. Регистрация пользователей: методы строк, множество логинов, наследник-админ ─────────
S7 = '''class User:
    def __init__(self, login):
        login = login.strip().lower()
        if len(login) < 3 or not login.isalnum():
            raise ValueError(f"Bad login: {login}")
        self.login = login

    def role(self):
        return "user"

    def greeting(self):
        return f"{self.login} ({self.role()})"


class Admin(User):
    def role(self):
        return "admin"

    def greeting(self):
        return super().greeting().upper()


taken = set()
users = []
for login, is_admin in requests:
    try:
        if is_admin:
            user = Admin(login)
        else:
            user = User(login)
        if user.login in taken:
            raise ValueError(f"Taken: {user.login}")
        taken.add(user.login)
        users.append(user)
        print(user.greeting())
    except ValueError as error:
        print(error)
admins = [user.login for user in users if user.role() == "admin"]
print(f"Users: {len(users)}, admins: {len(admins)}")
'''
TASKS.append(task(
    "py-zach52-logins", "Регистрация на форуме",
    ["requests"],
    {"requests": '[("  Mike ", False), ("root", True), ("mike", False), ("a!b", False), ("Zo", True)]'},
    [{"requests": "[]"}, {"requests": '[("Boss", True), ("BOSS", True)]'},
     {"requests": '[("anna1", False), ("bob_2", False)]'},
     {"requests": '[("Cat", False), ("dog", True), (" eel", False)]'}],
    'Обработай заявки на регистрацию на форуме и посчитай, сколько пользователей и администраторов зарегистрировано.\n\nВ `requests` каждая заявка — кортеж `(логин, администратор ли)`. Логины вводят как попало: с пробелами по краям и в разном регистре. `"  Mike "` и `"mike"` — один и тот же логин.',
    [
        'Создай класс `User`. Конструктор `__init__(self, login)` убирает пробелы по краям логина, переводит его в нижний регистр и сохраняет в `self.login`. Например, из `"  Mike "` получится `"mike"`.',
        'Если в очищенном логине меньше трёх символов или есть что-то кроме букв и цифр, конструктор бросает `ValueError` с сообщением `Bad login: <очищенный логин>`. Буквы и цифры проверяет `isalnum()`.',
        'Метод `role()` в `User` возвращает `"user"`, а `greeting()` — строку `<логин> (<role()>)`, например `mike (user)`.',
        'Создай наследника `Admin`. Его `role()` возвращает `"admin"`, а `greeting()` — родительское приветствие из `super().greeting()` в верхнем регистре, например `ROOT (ADMIN)`.',
        'Обработай заявки по порядку и храни занятые логины во множестве. Если очищенный логин уже занят, брось `ValueError` с сообщением `Taken: <логин>`. Для принятой заявки выведи `greeting()`, при ошибке — сообщение исключения.',
        'Генератором списка выбери логины администраторов. Выведи `Users: <принято заявок>, admins: <из них администраторов>`.',
    ],
    "`\"  Mike \".strip().lower()` даёт `\"mike\"`. Своё исключение можно бросить внутри того же `try`, где его ловят.",
    S7,
    [("логин не приводится к нижнему регистру", S7.replace("login = login.strip().lower()", "login = login.strip()")),
     ("повтор логина не проверяется", S7.replace('        if user.login in taken:\n            raise ValueError(f"Taken: {user.login}")\n', "")),
     ("приветствие админа без верхнего регистра", S7.replace("return super().greeting().upper()", "return super().greeting()"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Выбери администраторов генератором списка.")],
))

# ───────── 8. Концертный зал: атрибут класса для мест, наследник с наценкой, кортежи результата ─────────
S8 = '''class Hall:
    seats = 10

    def __init__(self):
        self.sold = 0

    def price(self, count):
        return count * 500

    def book(self, name, count):
        if count < 1:
            raise ValueError(f"{name}: bad count")
        if self.sold + count > self.seats:
            raise ValueError(f"{name}: only {self.seats - self.sold} left")
        self.sold += count
        return self.price(count)


class VipHall(Hall):
    seats = 4

    def price(self, count):
        return super().price(count) * 2 + 300


if vip:
    hall = VipHall()
else:
    hall = Hall()
receipts = []
for name, count in orders:
    try:
        receipts.append((name, hall.book(name, count)))
    except ValueError as error:
        print(error)
for name, cost in receipts:
    print(f"{name} pays {cost}")
print(f"Sold: {hall.sold}/{hall.seats}, revenue: {sum([cost for name, cost in receipts])}")
'''
TASKS.append(task(
    "py-zach52-concert", "Билеты на концерт",
    ["vip", "orders"],
    {"vip": "False", "orders": '[("Ann", 4), ("Bob", 0), ("Cid", 5), ("Dan", 2)]'},
    [{"vip": "True", "orders": '[("Ann", 4), ("Bob", 0), ("Cid", 5), ("Dan", 2)]'}, {"vip": "False", "orders": "[]"},
     {"vip": "True", "orders": '[("Eve", 3), ("Fay", 1), ("Gus", 1)]'}, {"vip": "False", "orders": '[("Hal", 10), ("Ida", -2)]'}],
    'Продай билеты на концерт по заказам и посчитай выручку. Заказ продаётся целиком или не продаётся совсем.\n\n`vip` равно `True`, если концерт проходит в малом VIP-зале. В `orders` заказы идут по порядку, каждый — кортеж `(имя, число билетов)`.',
    [
        'Создай класс `Hall` с атрибутом класса `seats = 10` — число мест. Конструктор `__init__(self)` задаёт `self.sold = 0`: проданных мест пока нет.',
        'Метод `price(count)` возвращает 500 рублей за каждый билет.',
        'Метод `book(name, count)` бросает `ValueError` с сообщением `<имя>: bad count`, если билетов меньше одного. Если свободных мест меньше, чем заказано, он бросает `ValueError` с сообщением `<имя>: only <свободных мест> left`.',
        'Если заказ можно продать, `book` увеличивает число проданных мест и возвращает `self.price(count)`.',
        'Создай наследника `VipHall` с атрибутом класса `seats = 4`. Переопредели `price`: вдвое больше `super().price(count)` и ещё 300 рублей за заказ. Например, 2 билета стоят 2300.',
        'Создай зал нужного класса. Успешные заказы сохраняй в список кортежей `(имя, сумма)`, при ошибке выведи сообщение исключения. Затем выведи `<имя> pays <сумма>` для каждого кортежа.',
        'Последней строкой выведи `Sold: <продано>/<мест>, revenue: <выручка>`. Выручку посчитай через `sum` по генератору списка.',
    ],
    "`self.seats` найдёт атрибут класса того зала, который создан: у `VipHall` он свой.",
    S8,
    [("места VIP-зала как в обычном", S8.replace("class VipHall(Hall):\n    seats = 4\n", "class VipHall(Hall):\n")),
     ("заказ продаётся частично", S8.replace('        if self.sold + count > self.seats:\n            raise ValueError(f"{name}: only {self.seats - self.sold} left")\n        self.sold += count\n        return self.price(count)',
                                               '        if self.sold + count > self.seats:\n            count = self.seats - self.sold\n        self.sold += count\n        return self.price(count)')),
     ("VIP-наценка без платы за заказ", S8.replace("return super().price(count) * 2 + 300", "return super().price(count) * 2"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Посчитай выручку через генератор списка."),
     ("classattr:Hall:seats", "Запиши seats непосредственно в теле класса Hall."), ("classattr:VipHall:seats", "Запиши seats непосредственно в теле класса VipHall.")],
))

# ───────── 9. Заправка: утиная типизация колонки и зарядки, finally, атрибут класса ─────────
S9 = '''class Pump:
    price = 60

    def cost(self, amount):
        if amount <= 0 or amount > 80:
            raise ValueError(f"Pump: bad amount {amount}")
        return amount * self.price


class PremiumPump(Pump):
    price = 75

    def cost(self, amount):
        return super().cost(amount) - 50


class Charger:
    def cost(self, amount):
        if amount <= 0:
            raise ValueError(f"Charger: bad amount {amount}")
        return amount * 20 + 100


stations = {"pump": Pump(), "premium": PremiumPump(), "charger": Charger()}
served = 0
attempts = 0
total = 0
for place, amount in sales:
    try:
        total += stations[place].cost(amount)
        served += 1
    except KeyError:
        print(f"Unknown place: {place}")
    except ValueError as error:
        print(error)
    finally:
        attempts += 1
print(f"Served: {served} of {attempts}")
print(f"Total: {total}")
'''
TASKS.append(task(
    "py-zach52-fuel", "Заправочная станция",
    ["sales"],
    {"sales": '[("pump", 40), ("charger", 30), ("premium", 90), ("diesel", 10), ("premium", 20), ("charger", 0)]'},
    [{"sales": "[]"}, {"sales": '[("pump", 80), ("pump", 81)]'},
     {"sales": '[("charger", 1), ("premium", 1)]'}, {"sales": '[("pump", -5), ("charger", -1)]'},
     {"sales": '[("gas", 5), ("pump", 1)]'}],
    'Подведи итоги смены на заправке: сколько продаж прошло успешно и сколько денег получено.\n\nНа станции три вида мест: `"pump"` — колонка с бензином, `"premium"` — колонка с премиальным топливом, `"charger"` — зарядка для электромобилей. В `sales` каждая продажа — кортеж `(место, количество)`, количество в литрах или киловатт-часах. Иногда оператор вводит место, которого на станции нет.',
    [
        'Создай класс `Pump` с атрибутом класса `price = 60`. Метод `cost(amount)` возвращает `amount * self.price`. Например, 40 литров стоят 2400.',
        'Добавь в начало `cost` проверку: если количество меньше 1 или больше 80, метод бросает `ValueError` с сообщением `Pump: bad amount <количество>`.',
        'Создай наследника `PremiumPump` с атрибутом класса `price = 75`. Его `cost` на 50 рублей меньше результата `super().cost(amount)`. Ограничения и сообщение об ошибке у него те же, что у `Pump`.',
        'Создай класс `Charger` без наследования, но с методом `cost(amount)`. При количестве меньше 1 он бросает `ValueError` с сообщением `Charger: bad amount <количество>`, иначе возвращает `amount * 20 + 100`. Верхнего предела у зарядки нет.',
        'Положи по объекту в словарь по названию места. Для каждой продажи возьми объект как `stations[place]` и вызови у него `cost`. В `try` считай успешные продажи и выручку.',
        'Ошибки двух видов обработай отдельными блоками `except`. Если места нет в словаре, Python бросит `KeyError`: выведи `Unknown place: <место>`. Если `cost` бросил `ValueError`, выведи сообщение исключения.',
        'Все попытки, успешные и неудачные, считай в блоке `finally`. Выведи `Served: <успешных> of <попыток>` и `Total: <выручка>`.',
    ],
    "Коду в цикле неважно, колонка перед ним или зарядка, — он только вызывает `cost`. `self.price` у премиальной колонки найдёт её собственный атрибут класса.",
    S9,
    [("премиальная колонка по обычной цене", S9.replace("class PremiumPump(Pump):\n    price = 75\n", "class PremiumPump(Pump):\n")),
     ("80 литров не принимаются", S9.replace("amount > 80", "amount >= 80")),
     ("попытки считаются только успешные", S9.replace("    finally:\n        attempts += 1\n", "").replace("        served += 1\n", "        served += 1\n        attempts += 1\n")),
     ("неизвестное место считается колонкой", S9.replace("stations[place].cost(amount)", "stations.get(place, stations[\"pump\"]).cost(amount)"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."),
     ("classattr:Pump:price", "Запиши price непосредственно в теле класса Pump."), ("classattr:PremiumPump:price", "Запиши price непосредственно в теле класса PremiumPump."),
     ("re:except\\s+KeyError", "Неизвестное место обработай отдельным except KeyError.")],
    constructs=("class", "for", "try", "finally"),
))

# ───────── 10. Забег: разбор времени mm:ss, property лучшего времени, генератор словаря ─────────
S10 = '''class Runner:
    def __init__(self, name):
        self.name = name
        self.times = []

    def add(self, text):
        try:
            minutes, seconds = text.split(":")
            minutes = int(minutes)
            seconds = int(seconds)
        except ValueError:
            raise ValueError(f"{self.name}: bad time {text}")
        if seconds > 59:
            raise ValueError(f"{self.name}: bad time {text}")
        self.times.append(minutes * 60 + seconds)

    @property
    def best(self):
        return min(self.times)

    def category(self):
        return "adult"


class JuniorRunner(Runner):
    def category(self):
        return "junior"


runners = {}
for name, text in laps:
    if name not in runners:
        if name in juniors:
            runners[name] = JuniorRunner(name)
        else:
            runners[name] = Runner(name)
    try:
        runners[name].add(text)
    except ValueError as error:
        print(error)
finished = [name for name in runners if runners[name].times]
for name in finished:
    best = runners[name].best
    print(f"{name} ({runners[name].category()}): {best // 60}:{best % 60:02d}")
print(f"Finished: {len(finished)} of {len(runners)}")
'''
TASKS.append(task(
    "py-zach52-race", "Забег на стадионе",
    ["juniors", "laps"],
    {"juniors": '("Kid",)', "laps": '[("Max", "5:20"), ("Kid", "6:05"), ("Max", "4:58"), ("Kid", "6:x1"), ("Ned", "7:75")]'},
    [{"juniors": "()", "laps": "[]"}, {"juniors": '("Amy", "Bo")', "laps": '[("Amy", "3:07"), ("Bo", "10:00"), ("Bo", "9:59")]'},
     {"juniors": "()", "laps": '[("Cy", "4:60"), ("Cy", "4:59")]'}, {"juniors": '("Di",)', "laps": '[("Di", "abc"), ("Ed", "12:01")]'}],
    'Подведи итоги забега: лучшее время каждого бегуна и сколько бегунов показали результат.\n\nВ `laps` каждая запись — кортеж `(имя, время)`, время записано строкой `"минуты:секунды"`. В кортеже `juniors` перечислены имена юниоров. Записи бывают с ошибками: буквы вместо цифр или больше 59 секунд.',
    [
        'Создай класс `Runner`. Конструктор `__init__(self, name)` сохраняет имя в `self.name` и задаёт пустой список времён `self.times = []`.',
        'Метод `add(text)` делит строку по двоеточию и переводит обе части через `int(...)`. Если разобрать строку не удалось, Python сам бросит `ValueError`: поймай его и брось свой `ValueError` с сообщением `<имя>: bad time <строка>`. То же сообщение нужно, если секунд больше 59. Верное время добавь в список в секундах: `"5:20"` — это 320.',
        'Добавь свойство `best` через `@property` — наименьшее время бегуна в секундах. Метод `category()` возвращает `"adult"`.',
        'Создай наследника `JuniorRunner`, у которого `category()` возвращает `"junior"`.',
        'Храни бегунов в словаре по имени. Объект нужного класса создаётся при первой записи бегуна, даже ошибочной. Для каждой записи вызови `add`, а ошибку поймай через `except ValueError` и выведи её сообщение.',
        'Генератором списка выбери бегунов хотя бы с одним верным кругом. Для каждого выведи `<имя> (<категория>): <минуты>:<секунды>`, секунды всегда двумя цифрами, например `4:58` или `6:05`. Две цифры с ведущим нулём даёт формат в f-строке: `f"{seconds:02d}"` превращает 5 в `05`. Последней строкой выведи `Finished: <с результатом> of <всего бегунов>`.',
    ],
    "`int(\"x1\")` сам бросает `ValueError` — поймай его внутри `add` и брось своё исключение с нужным сообщением. Две цифры секунд даёт f-строка `{seconds:02d}`.",
    S10,
    [("юниоры не отличаются", S10.replace("        return \"junior\"", "        return \"adult\"")),
     ("секунды одной цифрой", S10.replace("{best % 60:02d}", "{best % 60}")),
     ("60 секунд принимаются", S10.replace("if seconds > 59:", "if seconds > 60:"))],
    [INHERIT, ("re:@property", "Сделай best свойством через @property."), ("ListComp", "Выбери бегунов с результатом генератором списка.")],
))
