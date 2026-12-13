"""Зачёт Python K52: одна задача по всему курсу (темы 1–52, до raise).

Каждый сюжет требует своего класса с наследником (переопределение, в большинстве — super()), коллекции, генератора
списка/словаря, f-строк и обработки исключений (try/except, raise); по сюжетам распределены атрибуты класса,
property, finally, кортежи, множества, утиная типизация, методы строк. Структуры сюжетов различаются.
"""
from build import OutputTask

INHERIT = ("re:class\\s+\\w+\\s*\\(\\s*[A-Za-z_]\\w*\\s*\\)\\s*:", "Создай класс-наследник: class Child(Parent):")
BASE = [("ClassDef", "Опиши классы из условия."), ("Try", "Обработай ошибки блоком try/except."),
        ("Raise", "Сообщай об ошибке в данных инструкцией raise."), ("JoinedStr", "Строки вывода собери f-строками.")]


def task(slug, title, given, sample, hidden, intro, steps, hint, solution, wrong, extra, constructs=("class", "for", "try")):
    esc = lambda text: text.replace("{", "{{").replace("}", "}}")  # тексты — шаблоны str.format, значений в них нет
    intro, steps, hint = esc(intro), [esc(x) for x in steps], esc(hint)
    return OutputTask(skill="PY_RAISE_BASIC", difficulty=3, slug=slug, title=title, given=given, variants=[sample],
                      hidden=hidden, intro=intro, steps=steps, hint=hint, solution=solution, wrong=wrong,
                      constructs=list(constructs), must_use=BASE + extra)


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
    "Библиотека считает штрафы за просроченные книги. В `loans` — кортежи `(название, дней просрочки, редкая ли книга)`; "
    "библиотекарь иногда ошибается и вводит отрицательное число дней.",
    ["Создай класс `Loan` с атрибутом класса `daily_fine = 10` — штраф за день. Конструктор принимает название и дни просрочки "
     "и при отрицательных днях бросает `ValueError` с сообщением `Bad days: <название>`.",
     "Метод `fine()` возвращает дни просрочки, умноженные на `Loan.daily_fine`.",
     "Создай наследника `RareLoan`: его `fine()` втрое больше обычного — вызови `super().fine()`.",
     "Создай объекты по порядку (для редкой книги — `RareLoan`); при ошибке выведи сообщение исключения. Затем для каждой "
     "принятой книги выведи `<название>: <штраф>`.",
     "Генератором списка собери ненулевые штрафы и выведи `Fined: <сколько>, total: <сумма>`."],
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
        self.celsius = value

    @property
    def celsius(self):
        return self._celsius

    @celsius.setter
    def celsius(self, value):
        value = self.convert(value)
        if value < -90 or value > 60:
            raise ValueError(f"Impossible value in {self.city}")
        self._celsius = value

    def convert(self, value):
        return value


class FahrenheitReading(Reading):
    def convert(self, value):
        return (value - 32) * 5 // 9


by_city = {}
checked = 0
for city, value, unit in readings:
    try:
        if unit == "F":
            reading = FahrenheitReading(city, value)
        else:
            reading = Reading(city, value)
        if city not in by_city:
            by_city[city] = []
        by_city[city].append(reading.celsius)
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
    "Станции присылают замеры: в `readings` кортежи `(город, значение, шкала)`, шкала `\"C\"` — градусы Цельсия, `\"F\"` — Фаренгейта. "
    "Значения целые; на Земле температура бывает от -90 до 60 °C, остальное — сбой датчика.",
    ["Создай класс `Reading`: конструктор сохраняет город и записывает значение в свойство `celsius`. Сделай `celsius` через "
     "`@property` с сеттером: сеттер сначала переводит значение методом `convert(value)` (в `Reading` он возвращает значение как есть), "
     "а если результат меньше -90 или больше 60, бросает `ValueError` с сообщением `Impossible value in <город>`.",
     "Создай наследника `FahrenheitReading`, переопредели `convert`: `(value - 32) * 5 // 9`.",
     "Для каждого замера создай объект нужного класса и добавь `celsius` в список своего города в словаре (города в порядке первого "
     "верного замера). При ошибке выведи сообщение исключения. Число обработанных замеров считай в блоке `finally`.",
     "Выведи `Checked: <число>`, затем по каждому городу `<город>: min <наименьшая>, max <наибольшая>`."],
    "Сеттер срабатывает и в конструкторе при `self.celsius = value`, поэтому неверный объект не создаётся.",
    S2,
    [("граница 60 градусов не принимается", S2.replace("value > 60", "value >= 60")),
     ("Фаренгейт не пересчитывается", S2.replace("        return (value - 32) * 5 // 9", "        return value")),
     ("обработанными считаются только верные", S2.replace("    finally:\n        checked += 1\n", "").replace("        by_city[city].append(reading.celsius)\n", "        by_city[city].append(reading.celsius)\n        checked += 1\n"))],
    [INHERIT, ("re:@property", "Сделай celsius свойством через @property."), ("re:\\.setter", "Проверку значения напиши в сеттере свойства.")],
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
totals = {item.name: item.total() for item in items}
for name in totals:
    print(f"{name}: {totals[name]}")
amount = sum(totals.values())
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
    "В корзине `cart` — кортежи `(товар, цена, количество)`, названия товаров не повторяются; во множестве `sale` — товары со скидкой 20%. "
    "Количество иногда вводят неверно (ноль или меньше).",
    ["Создай класс `Item`: название, цена и количество; количество сделай свойством `qty` через `@property` с сеттером, который "
     "бросает `ValueError` с сообщением `Bad quantity for <товар>`, если количество меньше 1. Метод `total()` возвращает цену, умноженную на количество.",
     "Создай наследника `SaleItem`: его `total()` равен `super().total() * 80 // 100`.",
     "Создай объекты по порядку корзины (товар из `sale` — `SaleItem`), при ошибке выведи сообщение исключения.",
     "Генератором словаря собери `{название: total()}` и выведи строки `<товар>: <сумма>` в порядке корзины, затем `Sum: <итого>`.",
     "Если итог не меньше 3000, выведи `Free delivery`, иначе `Delivery: 300`."],
    "Проверка в сеттере срабатывает уже в конструкторе при `self.qty = qty`. Проверять товар на скидку удобно через `in` по множеству.",
    S3,
    [("скидка не применяется", S3.replace("return super().total() * 80 // 100", "return super().total()")),
     ("порог бесплатной доставки без равенства", S3.replace("amount >= 3000", "amount > 3000")),
     ("нулевое количество принимается", S3.replace("if value <= 0:", "if value < 0:"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("re:@property", "Сделай qty свойством через @property."),
     ("DictComp", "Собери суммы генератором словаря.")],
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
    if number not in cards:
        cards[number] = Card(number)
    card = cards[number]
    try:
        if action == "top":
            card.top_up(amount)
        else:
            card.ride()
            print(f"Card {number}: ride, left {card.balance}")
    except ValueError as error:
        print(error)
balances = [f"{number}={cards[number].balance}" for number in sorted(cards)]
print("Balances: " + ", ".join(balances))
'''
TASKS.append(task(
    "py-zach52-transport", "Транспортные карты",
    ["students", "events"],
    {"students": '{"S2"}', "events": '[("top", "A1", 120), ("ride", "A1", 0), ("ride", "S2", 0), ("top", "S2", 30), ("ride", "S2", 0), ("ride", "A1", 0), ("ride", "A1", 0)]'},
    [{"students": '{"Q1"}', "events": "[]"}, {"students": '{"S1", "S9"}', "events": '[("ride", "S1", 0)]'},
     {"students": "set()", "events": '[("top", "B5", 50), ("ride", "B5", 0), ("ride", "B5", 0)]'},
     {"students": '{"C3"}', "events": '[("top", "C3", 25), ("ride", "C3", 0), ("top", "D4", 10)]'}],
    "Турникеты записали события `events` — кортежи `(действие, номер карты, сумма)`: `\"top\"` — пополнение на сумму, `\"ride\"` — "
    "поездка (сумма 0). Во множестве `students` — номера студенческих карт. Все карты сначала пустые.",
    ["Создай класс `Card` с атрибутом класса `fare = 50`. Объект хранит номер и баланс (сначала 0); метод `price()` возвращает "
     "`Card.fare`, `top_up(amount)` пополняет баланс, `ride()` списывает `price()`, а если денег не хватает, бросает `ValueError` "
     "с сообщением `Card <номер>: not enough money`.",
     "Создай наследника `StudentCard`, у которого `price()` вдвое меньше: `super().price() // 2`.",
     "Храни карты в словаре по номеру: сначала создай `StudentCard` для всех номеров из `students`, а обычную `Card` — при первом "
     "событии с незнакомым номером.",
     "Обработай события по порядку. После успешной поездки выведи `Card <номер>: ride, left <баланс>`; при ошибке выведи сообщение исключения.",
     "В конце генератором списка собери строки `<номер>=<баланс>` для всех карт по возрастанию номера и выведи `Balances: ` и их через запятую с пробелом."],
    "`sorted(cards)` перебирает ключи словаря по алфавиту, а `\", \".join(...)` склеивает список строк.",
    S4,
    [("студенческая карта по полному тарифу", S4.replace("return super().price() // 2", "return super().price()")),
     ("поездка в долг", S4.replace("if self.balance < self.price():", "if self.balance < 0:")),
     ("балансы без сортировки", S4.replace("for number in sorted(cards)]", "for number in cards]"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."), ("ListComp", "Собери строки балансов генератором списка."),
     ("classattr:Card:fare", "Запиши fare непосредственно в теле класса Card.")],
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
    "Результаты олимпиады пришли строками вида `\"Имя: баллы\"` в `results`; имена не повторяются, а в баллах бывают опечатки "
    "(не число или вне диапазона 0–100). В `judge` указано, кто проверяет: `\"kind\"`, `\"strict\"` или `\"robot\"`.",
    ["Создай класс `Judge` с методом `grade(score)`: при баллах вне 0–100 он бросает `ValueError` с сообщением `Bad score: <баллы>`; "
     "иначе возвращает 5 от 85 баллов, 4 от 70, 3 от 50, иначе 2.",
     "Создай наследника `StrictJudge`: через `super().grade(score)` получи обычную оценку, но пятёрку ставь только от 95 баллов (иначе 4).",
     "Создай класс `Robot` без наследования, но тоже с методом `grade(score)`: та же проверка диапазона, 5 только за 100 баллов, иначе 2.",
     "Положи по объекту в словарь `{\"kind\": ..., \"strict\": ..., \"robot\": ...}` и бери проверяющего по `judge`. Каждую строку раздели "
     "по двоеточию, имя очисти от пробелов, баллы переведи `int(...)`: если перевод бросил `ValueError`, выведи `<имя>: not a number` "
     "и переходи к следующей строке. Ошибку диапазона из `grade` поймай и выведи `<имя>: <сообщение исключения>`.",
     "Выведи оценки `<имя> -> <оценка>` в порядке строк, затем `Different grades: ` и число разных оценок (через множество)."],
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
    "Смотритель составляет дневную норму корма. В `animals` — кортежи `(кличка, вес в кг, питание)`: `\"plants\"`, `\"meat\"` или "
    "`\"other\"`. Вес иногда записывают с ошибкой — ноль или меньше.",
    ["Создай класс `Animal`: конструктор принимает кличку и вес и при весе меньше 1 бросает `ValueError` с сообщением "
     "`<кличка>: bad weight`. Метод `food()` возвращает `weight // 20`, метод `kind()` — строку `\"other\"`.",
     "Создай наследника `Herbivore`: `food()` на 2 кг больше родительского (через `super()`), `kind()` возвращает `\"plants\"`.",
     "Создай наследника `Predator`: `food()` равен `weight // 10`, `kind()` возвращает `\"meat\"`.",
     "Для каждого животного создай объект нужного класса и выведи `<кличка>: <корм> kg`; при ошибке выведи сообщение исключения. "
     "Сумму корма по виду (`kind()`) копи в словаре.",
     "Выведи суммы по видам в алфавитном порядке `<вид>: <сумма> kg`. Генератором списка выбери виды, где сумма не меньше 10, и выведи `Heavy: <сколько>`."],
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
    "Форум получил заявки на регистрацию: в `requests` кортежи `(логин, администратор ли)`. Логины вводят как попало — с пробелами "
    "по краям и в разном регистре.",
    ["Создай класс `User`: конструктор убирает пробелы по краям логина и переводит его в нижний регистр; если в нём меньше трёх "
     "символов или есть не только буквы и цифры (`isalnum()`), бросает `ValueError` с сообщением `Bad login: <очищенный логин>`.",
     "У `User` методы `role()` — возвращает `\"user\"` — и `greeting()` — строку `<логин> (<role()>)`.",
     "Создай наследника `Admin`: `role()` возвращает `\"admin\"`, а `greeting()` — родительское приветствие (через `super()`) в верхнем регистре.",
     "Обработай заявки по порядку, храня занятые логины во множестве: если очищенный логин уже занят, брось `ValueError` с сообщением "
     "`Taken: <логин>`. Для принятой заявки выведи `greeting()`, при ошибке — сообщение исключения.",
     "Генератором списка выбери логины администраторов и выведи `Users: <принято>, admins: <из них админов>`."],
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
    "Продаются билеты на концерт: `vip` — проходит ли он в малом VIP-зале, `orders` — заказы по порядку, кортежи `(имя, число билетов)`. "
    "Билеты продаются, пока хватает мест.",
    ["Создай класс `Hall` с атрибутом класса `seats = 10`; объект хранит число проданных мест (сначала 0). Метод `price(count)` — "
     "500 рублей за билет.",
     "Метод `book(name, count)` бросает `ValueError` с сообщением `<имя>: bad count`, если билетов меньше одного, и `<имя>: only <сколько> left`, "
     "если мест не хватает (заказ тогда не продаётся целиком). Иначе увеличивает проданные места и возвращает `self.price(count)`.",
     "Создай наследника `VipHall` с атрибутом класса `seats = 4` и переопредели `price`: вдвое дороже обычного плюс 300 рублей за заказ (через `super()`).",
     "Создай зал нужного класса. Успешные заказы сохраняй в список кортежей `(имя, сумма)`, при ошибке выводи сообщение исключения. "
     "Затем выведи для каждого кортежа `<имя> pays <сумма>`.",
     "В конце выведи `Sold: <продано>/<мест>, revenue: <выручка>`; выручку посчитай через `sum` по генератору списка."],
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
    {"sales": '[("pump", 40), ("charger", 30), ("premium", 90), ("premium", 20), ("charger", 0)]'},
    [{"sales": "[]"}, {"sales": '[("pump", 80), ("pump", 81)]'},
     {"sales": '[("charger", 1), ("premium", 1)]'}, {"sales": '[("pump", -5), ("charger", -1)]'}],
    "На станции три вида мест: `\"pump\"` — колонка с бензином, `\"premium\"` — колонка с премиальным топливом, `\"charger\"` — зарядка "
    "для электромобилей. В `sales` — кортежи `(место, количество)`: литры или киловатт-часы.",
    ["Создай класс `Pump` с атрибутом класса `price = 60` и методом `cost(amount)`: для количества меньше 1 или больше 80 он "
     "бросает `ValueError` с сообщением `Pump: bad amount <количество>`, иначе возвращает `amount * self.price`.",
     "Создай наследника `PremiumPump` с атрибутом класса `price = 75`; его `cost` на 50 рублей меньше родительского (через `super()`).",
     "Создай класс `Charger` без наследования, но с методом `cost(amount)`: при количестве меньше 1 — `ValueError` с сообщением "
     "`Charger: bad amount <количество>`, иначе `amount * 20 + 100`.",
     "Положи по объекту в словарь по названию места и для каждой продажи вызывай `cost` у нужного объекта. Ошибку выводи сообщением "
     "исключения; число попыток считай в блоке `finally`, а успешные продажи и выручку — в `try`.",
     "Выведи `Served: <успешных> of <попыток>` и `Total: <выручка>`."],
    "Коду в цикле неважно, колонка перед ним или зарядка, — он только вызывает `cost`. `self.price` у премиальной колонки найдёт её собственный атрибут класса.",
    S9,
    [("премиальная колонка по обычной цене", S9.replace("class PremiumPump(Pump):\n    price = 75\n", "class PremiumPump(Pump):\n")),
     ("80 литров не принимаются", S9.replace("amount > 80", "amount >= 80")),
     ("попытки считаются только успешные", S9.replace("    finally:\n        attempts += 1\n", "").replace("        served += 1\n", "        served += 1\n        attempts += 1\n"))],
    [INHERIT, ("re:super\\(\\)", "В наследнике вызови метод родителя через super()."),
     ("classattr:Pump:price", "Запиши price непосредственно в теле класса Pump."), ("classattr:PremiumPump:price", "Запиши price непосредственно в теле класса PremiumPump.")],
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
best = {name: runners[name].best for name in runners if runners[name].times}
for name in best:
    print(f"{name} ({runners[name].category()}): {best[name] // 60}:{best[name] % 60:02d}")
print(f"Finished: {len(best)} of {len(runners)}")
'''
TASKS.append(task(
    "py-zach52-race", "Забег на стадионе",
    ["juniors", "laps"],
    {"juniors": '("Kid",)', "laps": '[("Max", "5:20"), ("Kid", "6:05"), ("Max", "4:58"), ("Kid", "6:x1"), ("Ned", "7:75")]'},
    [{"juniors": "()", "laps": "[]"}, {"juniors": '("Amy", "Bo")', "laps": '[("Amy", "3:07"), ("Bo", "10:00"), ("Bo", "9:59")]'},
     {"juniors": "()", "laps": '[("Cy", "4:60"), ("Cy", "4:59")]'}, {"juniors": '("Di",)', "laps": '[("Di", "abc"), ("Ed", "12:01")]'}],
    "Секундомер записал круги: в `laps` — кортежи `(имя, время)`, время строкой `\"минуты:секунды\"`. В кортеже `juniors` — имена "
    "юниоров. Записи бывают с ошибками: буквы вместо цифр или секунд больше 59.",
    ["Создай класс `Runner`: имя и пустой список времён в секундах. Метод `add(text)` делит строку по двоеточию и переводит части "
     "в числа через `int(...)`. Если разобрать строку не удалось (Python сам бросает `ValueError`) или секунд больше 59, метод бросает "
     "`ValueError` с сообщением `<имя>: bad time <строка>`; иначе добавляет время в секундах.",
     "Добавь свойство `best` через `@property` — наименьшее время бегуна, и метод `category()`, возвращающий `\"adult\"`.",
     "Создай наследника `JuniorRunner`, у которого `category()` возвращает `\"junior\"`.",
     "Храни бегунов в словаре по имени (объект нужного класса создаётся при первой записи бегуна, даже ошибочной). Для каждой записи "
     "вызывай `add`, а ошибку поймай `except ValueError` и выведи её сообщение.",
     "Генератором словаря собери `{имя: best}` для бегунов с хотя бы одним верным кругом и выведи `<имя> (<категория>): <м>:<сс>` "
     "(секунды двумя цифрами), затем `Finished: <с результатом> of <всего бегунов>`."],
    "`int(\"x1\")` сам бросает `ValueError` — поймай его внутри `add` и брось своё исключение с нужным сообщением. Две цифры секунд даёт f-строка `{seconds:02d}`.",
    S10,
    [("юниоры не отличаются", S10.replace("        return \"junior\"", "        return \"adult\"")),
     ("секунды одной цифрой", S10.replace("{best[name] % 60:02d}", "{best[name] % 60}")),
     ("60 секунд принимаются", S10.replace("if seconds > 59:", "if seconds > 60:"))],
    [INHERIT, ("re:@property", "Сделай best свойством через @property."), ("DictComp", "Собери лучшие времена генератором словаря.")],
))
