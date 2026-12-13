"""Аттестация Python K47 (14 декабря): одна задача по темам 1–47, без генераторов и исключений.

Каждый сюжет требует собственного класса с наследником (переопределение, super()), подходящих коллекций (словарь,
множество, список, кортежи), цикла, условий и f-строк; по сюжетам распределены атрибуты класса, property и утиная
типизация. Не слабее комплекта 1 декабря (тема 37), владелец, 2026-12-13.
"""
from build import OutputTask

INHERIT = ("re:class\\s+\\w+\\s*\\(\\s*[A-Za-z_]\\w*\\s*\\)\\s*:", "Создай класс-наследник: class Child(Parent):")
SUPER = ("re:super\\(\\)", "В наследнике вызови метод родителя через super().")
BASE = [("ClassDef", "Опиши классы из условия."), INHERIT, ("JoinedStr", "Строки вывода собери f-строками.")]


def task(slug, title, given, sample, hidden, intro, steps, hint, solution, wrong, extra):
    esc = lambda text: text.replace("{", "{{").replace("}", "}}")  # тексты — шаблоны str.format, значений в них нет
    return OutputTask(skill="PY_COLLECTION_SELECTION", difficulty=3, slug=slug, title=title, given=given, variants=[sample],
                      hidden=hidden, intro=esc(intro), steps=[esc(x) for x in steps], hint=esc(hint), solution=solution,
                      wrong=wrong, constructs=["class", "for"], must_use=BASE + extra)


TASKS = []

# ───────── 1. Аптека: наследник с проверкой рецепта, словарь лекарств, множество неизвестных ─────────
S1 = '''class Medicine:
    def __init__(self, name, price, stock):
        self.name = name
        self.price = price
        self.stock = stock

    def allowed(self, has_rx):
        return True

    def sell(self, qty, has_rx):
        if not self.allowed(has_rx):
            return "need prescription"
        if qty > self.stock:
            return "only " + str(self.stock)
        self.stock -= qty
        return f"sold {qty} for {qty * self.price}"


class RxMedicine(Medicine):
    def allowed(self, has_rx):
        return has_rx and super().allowed(has_rx)


shelf = {}
for name, price, stock, rx in catalog:
    if rx:
        shelf[name] = RxMedicine(name, price, stock)
    else:
        shelf[name] = Medicine(name, price, stock)
unknown = set()
for name, qty, has_rx in orders:
    if name not in shelf:
        unknown.add(name)
        print(f"{name}: unknown")
    else:
        print(f"{name}: {shelf[name].sell(qty, has_rx)}")
for name in shelf:
    print(f"Left {name}: {shelf[name].stock}")
print(f"Unknown names: {len(unknown)}")
'''
TASKS.append(task(
    "py-att47-pharmacy", "Аптека",
    ["catalog", "orders"],
    {"catalog": '[("aspirin", 90, 5, False), ("insulin", 700, 2, True)]',
     "orders": '[("aspirin", 2, False), ("insulin", 1, False), ("vitamin", 1, False), ("insulin", 3, True), ("vitamin", 2, True), ("insulin", 2, True)]'},
    [{"catalog": "[]", "orders": "[]"}, {"catalog": '[("zinc", 50, 0, False)]', "orders": '[("zinc", 1, True), ("iron", 1, False)]'},
     {"catalog": '[("a", 10, 3, True), ("b", 20, 3, False)]', "orders": '[("a", 3, True), ("b", 4, False), ("a", 1, True)]'},
     {"catalog": '[("c", 5, 9, True)]', "orders": '[("c", 0, False), ("d", 1, False), ("d", 1, False)]'}],
    "В каталоге аптеки `catalog` — кортежи `(название, цена, остаток, по рецепту ли)`, названия не повторяются. Заказы `orders` — кортежи "
    "`(название, количество, есть ли рецепт)` по порядку.",
    ["Создай класс `Medicine`: название, цена и остаток. Метод `allowed(has_rx)` возвращает `True` — обычное лекарство продаётся всем.",
     "Метод `sell(qty, has_rx)`: если `allowed(has_rx)` ложно, вернуть строку `need prescription`; если количество больше остатка — "
     "`only <остаток>`; иначе уменьшить остаток и вернуть `sold <количество> for <сумма>`.",
     "Создай наследника `RxMedicine`: его `allowed` разрешает продажу только при рецепте и при этом спрашивает родителя через `super()`.",
     "Собери словарь `название → объект` нужного класса. Для каждого заказа выведи `<название>: <результат sell>`, а для названия не из "
     "каталога — `<название>: unknown`, запомнив его во множестве.",
     "Выведи остатки всех лекарств в порядке каталога строками `Left <название>: <остаток>`, затем `Unknown names: ` и число разных неизвестных названий."],
    "Метод `sell` написан только в `Medicine`, но вызывает `self.allowed(...)` — у рецептурного лекарства сработает его вариант.",
    S1,
    [("рецепт не проверяется", S1.replace("        return has_rx and super().allowed(has_rx)", "        return super().allowed(has_rx)")),
     ("продажа всего остатка запрещена", S1.replace("if qty > self.stock:", "if qty >= self.stock:")),
     ("неизвестные считаются с повторами", S1.replace("unknown = set()", "unknown = []").replace("unknown.add(name)", "unknown.append(name)"))],
    [SUPER, ("collection:dict", "Храни лекарства в словаре по названию."), ("collection:set", "Неизвестные названия собери во множество.")],
))

# ───────── 2. Шахматный клуб: property рейтинга, наследник-мастер, словарь игроков ─────────
S2 = '''class Player:
    def __init__(self, name, rating):
        self.name = name
        self.rating = rating

    @property
    def rating(self):
        return self._rating

    @rating.setter
    def rating(self, value):
        if value < 100:
            value = 100
        self._rating = value

    def gain(self):
        return 20


class Master(Player):
    def gain(self):
        return super().gain() // 2


club = {}
for name, rating, title in members:
    if title == "master":
        club[name] = Master(name, rating)
    else:
        club[name] = Player(name, rating)
for winner, loser in games:
    if winner not in club or loser not in club:
        print(f"Skip: {winner} - {loser}")
        continue
    points = club[winner].gain()
    club[winner].rating += points
    club[loser].rating -= points
    print(f"{winner} +{points}, {loser} -{points}")
leader = None
for name in club:
    print(f"{name}: {club[name].rating}")
    if leader is None or club[name].rating > club[leader].rating:
        leader = name
if leader is not None:
    print(f"Leader: {leader}")
'''
TASKS.append(task(
    "py-att47-chess", "Шахматный клуб",
    ["members", "games"],
    {"members": '[("Ann", 1200, "none"), ("Max", 1500, "master"), ("Leo", 110, "none")]',
     "games": '[("Ann", "Max"), ("Max", "Leo"), ("Ann", "Bob"), ("Leo", "Ann")]'},
    [{"members": "[]", "games": "[]"}, {"members": '[("Kim", 100, "master"), ("Ola", 100, "none")]', "games": '[("Ola", "Kim"), ("Ola", "Kim")]'},
     {"members": '[("Sam", 900, "none")]', "games": '[("Sam", "Tom")]'},
     {"members": '[("Ida", 1000, "master"), ("Joe", 1000, "master")]', "games": '[("Joe", "Ida"), ("Ida", "Joe")]'}],
    "В клубе `members` — кортежи `(имя, рейтинг, звание)`, звание `\"master\"` или `\"none\"`; имена не повторяются. В `games` — партии по порядку, "
    "кортежи `(победитель, проигравший)`; иногда записан гость не из клуба.",
    ["Создай класс `Player` с именем и свойством `rating` через `@property` с сеттером: рейтинг не опускается ниже 100 — меньшее значение сеттер "
     "заменяет на 100.",
     "Метод `gain()` возвращает 20 — сколько очков игрок получает за победу (столько же теряет проигравший).",
     "Создай наследника `Master`: его `gain()` вдвое меньше родительского (через `super()`).",
     "Собери словарь `имя → игрок` нужного класса. Для каждой партии: если кого-то нет в клубе, выведи `Skip: <победитель> - <проигравший>`; иначе "
     "возьми `gain()` победителя, прибавь его победителю и отними у проигравшего, выведи `<победитель> +<очки>, <проигравший> -<очки>`.",
     "Выведи рейтинги в порядке клуба строками `<имя>: <рейтинг>` и `Leader: ` и имя лидера (при равенстве — стоящий раньше). Если клуб пуст, ничего не выводи."],
    "`club[loser].rating -= points` проходит через сеттер, поэтому рейтинг сам не опустится ниже 100.",
    S2,
    [("рейтинг уходит ниже 100", S2.replace("        if value < 100:\n            value = 100\n", "")),
     ("мастер получает полные очки", S2.replace("        return super().gain() // 2", "        return super().gain()")),
     ("при равенстве лидер — последний", S2.replace("club[name].rating > club[leader].rating", "club[name].rating >= club[leader].rating"))],
    [SUPER, ("re:@property", "Сделай rating свойством через @property."), ("re:\\.setter", "Ограничение рейтинга напиши в сеттере."),
     ("collection:dict", "Храни игроков в словаре по имени.")],
))

# ───────── 3. Каршеринг: атрибут класса, наследник, словарь машин, множество занятых ─────────
S3 = '''class Car:
    per_minute = 8

    def __init__(self, plate):
        self.plate = plate
        self.earned = 0

    def cost(self, minutes):
        return minutes * self.per_minute

    def drive(self, minutes):
        price = self.cost(minutes)
        self.earned += price
        return price


class ElectricCar(Car):
    per_minute = 6

    def cost(self, minutes):
        return super().cost(minutes) + 30


fleet = {}
for plate, kind in cars:
    if kind == "electric":
        fleet[plate] = ElectricCar(plate)
    else:
        fleet[plate] = Car(plate)
used = set()
for plate, minutes in trips:
    if plate not in fleet:
        print(f"Unknown car {plate}")
        continue
    used.add(plate)
    print(f"{plate}: {minutes} min, {fleet[plate].drive(minutes)} rub")
for plate in fleet:
    print(f"{plate} earned {fleet[plate].earned}")
idle = []
for plate in fleet:
    if plate not in used:
        idle.append(plate)
print(f"Idle: {len(idle)}")
'''
TASKS.append(task(
    "py-att47-carsharing", "Каршеринг",
    ["cars", "trips"],
    {"cars": '[("A1", "petrol"), ("E7", "electric"), ("B2", "petrol")]', "trips": '[("E7", 20), ("A1", 15), ("X9", 5), ("E7", 0)]'},
    [{"cars": "[]", "trips": "[]"}, {"cars": '[("Q1", "electric")]', "trips": '[("Q1", 10), ("Q1", 1)]'},
     {"cars": '[("P1", "petrol"), ("P2", "petrol")]', "trips": '[("P3", 4)]'},
     {"cars": '[("M1", "petrol"), ("M2", "electric")]', "trips": '[("M1", 60), ("M1", 0)]'}],
    "Сервис каршеринга подводит итоги дня. В `cars` — кортежи `(номер, тип)`, тип `\"electric\"` или `\"petrol\"`; номера не повторяются. "
    "В `trips` — поездки по порядку, кортежи `(номер, минуты)`; номер может оказаться ошибочным.",
    ["Создай класс `Car` с атрибутом класса `per_minute = 8`. Объект хранит номер и заработок (сначала 0). Метод `cost(minutes)` возвращает "
     "`minutes * self.per_minute`, метод `drive(minutes)` прибавляет стоимость к заработку и возвращает её.",
     "Создай наследника `ElectricCar` с атрибутом класса `per_minute = 6` и переопредели `cost`: к обычному расчёту (через `super()`) "
     "прибавляется 30 рублей за зарядку.",
     "Собери словарь `номер → машина` нужного класса. Для каждой поездки: если номера нет, выведи `Unknown car <номер>`; иначе запомни номер "
     "во множестве использованных и выведи `<номер>: <минуты> min, <стоимость> rub`.",
     "Выведи заработок каждой машины в порядке `cars` строками `<номер> earned <сумма>`. Затем собери в список машины, которые ни разу не ездили, "
     "и выведи `Idle: ` и их число."],
    "`self.per_minute` найдёт атрибут класса той машины, которая создана, — у электромобиля он свой.",
    S3,
    [("электромобиль по цене обычной машины", S3.replace("class ElectricCar(Car):\n    per_minute = 6\n", "class ElectricCar(Car):\n")),
     ("плата за зарядку не берётся", S3.replace("        return super().cost(minutes) + 30", "        return super().cost(minutes)")),
     ("простой по всем машинам", S3.replace("    used.add(plate)\n", ""))],
    [SUPER, ("classattr:Car:per_minute", "Запиши per_minute непосредственно в теле класса Car."),
     ("classattr:ElectricCar:per_minute", "Запиши per_minute непосредственно в теле класса ElectricCar."),
     ("collection:dict", "Храни машины в словаре по номеру."), ("collection:set", "Использованные номера собери во множество.")],
))

# ───────── 4. Кружки по интересам: атрибут класса, места, словарь кружков, множество записанных ─────────
S4 = '''class Club:
    fee = 1000

    def __init__(self, name, places):
        self.name = name
        self.places = places
        self.members = []

    def join(self, student):
        if student in self.members:
            return "already"
        if len(self.members) >= self.places:
            return "full"
        self.members.append(student)
        return "joined"

    def price(self):
        return self.fee


class SportClub(Club):
    fee = 1500

    def price(self):
        return super().price() + 200


clubs = {}
for name, places, sport in offers:
    if sport:
        clubs[name] = SportClub(name, places)
    else:
        clubs[name] = Club(name, places)
enrolled = set()
for student, name in requests:
    result = clubs[name].join(student)
    print(f"{student} -> {name}: {result}")
    if result == "joined":
        enrolled.add(student)
for name in clubs:
    club = clubs[name]
    print(f"{name} ({club.price()} rub): {len(club.members)}/{club.places}")
print(f"Enrolled students: {len(enrolled)}")
'''
TASKS.append(task(
    "py-att47-clubs", "Кружки по интересам",
    ["offers", "requests"],
    {"offers": '[("Chess", 2, False), ("Judo", 1, True)]',
     "requests": '[("Ann", "Judo"), ("Bob", "Judo"), ("Bob", "Chess"), ("Ann", "Chess"), ("Ann", "Chess"), ("Cid", "Chess")]'},
    [{"offers": '[("Art", 3, False)]', "requests": "[]"}, {"offers": '[("Swim", 0, True)]', "requests": '[("Eva", "Swim")]'},
     {"offers": '[("Code", 5, False), ("Run", 5, True)]', "requests": '[("Ida", "Run"), ("Ida", "Code"), ("Joe", "Run")]'},
     {"offers": '[("Draw", 1, False)]', "requests": '[("Kai", "Draw"), ("Kai", "Draw"), ("Lea", "Draw")]'}],
    "Дом творчества записывает детей в кружки. В `offers` — кортежи `(название, мест, спортивный ли)`, названия не повторяются. "
    "В `requests` — заявки по порядку, кортежи `(ребёнок, кружок)`; кружок всегда из `offers`.",
    ["Создай класс `Club` с атрибутом класса `fee = 1000` — плата за месяц. Объект хранит название, число мест и список записанных (сначала пустой).",
     "Метод `join(student)` возвращает `already`, если ребёнок уже записан, `full`, если мест нет, иначе записывает его и возвращает `joined`. "
     "Метод `price()` возвращает `self.fee`.",
     "Создай наследника `SportClub` с атрибутом класса `fee = 1500` и переопредели `price()`: к плате (через `super()`) прибавляется 200 рублей за форму.",
     "Собери словарь `название → кружок` нужного класса. Для каждой заявки выведи `<ребёнок> -> <кружок>: <результат join>`, а успешно записанных "
     "детей собирай во множество.",
     "Выведи кружки в порядке `offers` строками `<название> (<price()> rub): <записано>/<мест>`, затем `Enrolled students: ` и число разных записанных детей."],
    "`len(self.members)` — сколько детей уже записано. Множество учтёт ребёнка один раз, даже если он записан в два кружка.",
    S4,
    [("одно место остаётся пустым", S4.replace("if len(self.members) >= self.places:", "if len(self.members) + 1 >= self.places:")),
     ("спортивный кружок без формы", S4.replace("        return super().price() + 200", "        return super().price()")),
     ("дети считаются по заявкам", S4.replace("enrolled = set()", "enrolled = []").replace("enrolled.add(student)", "enrolled.append(student)"))],
    [SUPER, ("classattr:Club:fee", "Запиши fee непосредственно в теле класса Club."), ("classattr:SportClub:fee", "Запиши fee непосредственно в теле класса SportClub."),
     ("collection:dict", "Храни кружки в словаре по названию."), ("collection:set", "Записанных детей собери во множество.")],
))

# ───────── 5. Урожай: наследник-теплица, утиная типизация сада, словарь по культурам ─────────
S5 = '''class Bed:
    def __init__(self, crop, area):
        self.crop = crop
        self.area = area

    def harvest(self):
        return self.area * 2


class Greenhouse(Bed):
    def harvest(self):
        return super().harvest() * 3


class Orchard:
    def __init__(self, crop, trees):
        self.crop = crop
        self.trees = trees

    def harvest(self):
        return self.trees * 15


places = []
for kind, crop, size in plots:
    if kind == "greenhouse":
        places.append(Greenhouse(crop, size))
    elif kind == "orchard":
        places.append(Orchard(crop, size))
    else:
        places.append(Bed(crop, size))
totals = {}
for place in places:
    totals[place.crop] = totals.get(place.crop, 0) + place.harvest()
best = None
for crop in sorted(totals):
    print(f"{crop}: {totals[crop]} kg")
    if best is None or totals[crop] > totals[best]:
        best = crop
if best is None:
    print("No harvest")
else:
    print(f"Best: {best}")
'''
TASKS.append(task(
    "py-att47-harvest", "Урожай на даче",
    ["plots"],
    {"plots": '[("bed", "potato", 10), ("greenhouse", "tomato", 3), ("orchard", "apple", 2), ("bed", "tomato", 1)]'},
    [{"plots": "[]"}, {"plots": '[("orchard", "pear", 0), ("bed", "beet", 0)]'},
     {"plots": '[("greenhouse", "cucumber", 5), ("bed", "carrot", 15)]'},
     {"plots": '[("bed", "onion", 4), ("orchard", "cherry", 1), ("greenhouse", "onion", 1)]'}],
    "Дачник записал свои участки: в `plots` кортежи `(тип, культура, размер)`. Тип `\"bed\"` — грядка (размер в квадратных метрах), `\"greenhouse\"` — "
    "теплица (тоже в метрах), `\"orchard\"` — сад (размер — число деревьев). Одна культура может расти в нескольких местах.",
    ["Создай класс `Bed` с культурой и площадью и методом `harvest()`: 2 кг с квадратного метра.",
     "Создай наследника `Greenhouse`: урожай втрое больше, чем у грядки той же площади (через `super()`).",
     "Создай класс `Orchard` без наследования, но тоже с полем культуры и методом `harvest()`: 15 кг с дерева.",
     "Создай объекты нужных классов в список и в одном цикле сложи урожай по культурам в словаре — цикл вызывает `harvest()`, не проверяя класс.",
     "Выведи культуры по алфавиту строками `<культура>: <кг> kg`, затем `Best: ` и культура с наибольшим урожаем (при равенстве — первая по алфавиту). "
     "Если участков нет, выведи `No harvest`."],
    "Циклу неважно, грядка перед ним, теплица или сад: у всех есть `crop` и `harvest()` — это утиная типизация.",
    S5,
    [("теплица как грядка", S5.replace("        return super().harvest() * 3", "        return super().harvest()")),
     ("культуры в порядке записей", S5.replace("for crop in sorted(totals):", "for crop in totals:")),
     ("урожай культуры только с последнего места", S5.replace("totals[place.crop] = totals.get(place.crop, 0) + place.harvest()", "totals[place.crop] = place.harvest()"))],
    [SUPER, ("collection:dict", "Сложи урожай в словаре по культурам."), ("collection:list", "Сохрани участки в списке.")],
))

# ───────── 6. Прокат инструментов: «защищённое» поле, property доступности, наследник с залогом ─────────
S6 = '''class Tool:
    def __init__(self, name, day_price):
        self.name = name
        self.day_price = day_price
        self._renter = None

    @property
    def available(self):
        return self._renter is None

    def deposit(self):
        return 0

    def take(self, person, days):
        if not self.available:
            return f"busy ({self._renter})"
        self._renter = person
        return f"{days * self.day_price + self.deposit()} rub"

    def give_back(self):
        self._renter = None


class PowerTool(Tool):
    def deposit(self):
        return super().deposit() + 2000


tools = {}
for name, price, power in stock:
    if power:
        tools[name] = PowerTool(name, price)
    else:
        tools[name] = Tool(name, price)
for action, name, person, days in log:
    tool = tools[name]
    if action == "take":
        print(f"{person} takes {name}: {tool.take(person, days)}")
    else:
        tool.give_back()
        print(f"{name} returned")
free = []
for name in tools:
    if tools[name].available:
        free.append(name)
if free:
    print(f"Free: {', '.join(free)}")
else:
    print("Free: none")
'''
TASKS.append(task(
    "py-att47-tool-rental", "Прокат инструментов",
    ["stock", "log"],
    {"stock": '[("drill", 300, True), ("ladder", 150, False), ("saw", 200, True)]',
     "log": '[("take", "drill", "Ann", 2), ("take", "drill", "Bob", 1), ("take", "ladder", "Bob", 3), ("back", "drill", "", 0), ("take", "drill", "Bob", 1)]'},
    [{"stock": '[("rake", 50, False)]', "log": "[]"}, {"stock": '[("mixer", 500, True)]', "log": '[("take", "mixer", "Kim", 0), ("take", "mixer", "Kim", 2)]'},
     {"stock": '[("axe", 100, False), ("hoe", 80, False)]', "log": '[("take", "hoe", "Ola", 4), ("back", "hoe", "", 0), ("back", "axe", "", 0)]'},
     {"stock": '[("jack", 250, True), ("pump", 120, False)]', "log": '[("take", "pump", "Pat", 1), ("take", "jack", "Pat", 1)]'}],
    "Пункт проката ведёт журнал. В `stock` — кортежи `(инструмент, цена за день, электрический ли)`, названия не повторяются. В `log` — записи по порядку, "
    "кортежи `(действие, инструмент, клиент, дни)`: `\"take\"` — выдача, `\"back\"` — возврат (клиент и дни тогда не важны).",
    ["Создай класс `Tool`: название, цена за день и «защищённое» поле `_renter` — кто сейчас взял инструмент (сначала `None`). Свойство `available` "
     "через `@property` возвращает `True`, если инструмент свободен.",
     "Метод `deposit()` возвращает 0 — залог. Метод `take(person, days)`: если инструмент занят, вернуть `busy (<кто взял>)`; иначе запомнить клиента и "
     "вернуть `<дни * цена + залог> rub`. Метод `give_back()` освобождает инструмент.",
     "Создай наследника `PowerTool`: его залог на 2000 рублей больше родительского (через `super()`).",
     "Собери словарь `название → инструмент` нужного класса. Для выдачи выведи `<клиент> takes <инструмент>: <результат take>`, для возврата — "
     "вызови `give_back()` и выведи `<инструмент> returned`.",
     "В конце собери в список свободные инструменты в порядке `stock` и выведи `Free: ` и их через запятую с пробелом, а если свободных нет — `Free: none`."],
    "Свойство читается без скобок: `tool.available`. Подчёркивание в `_renter` говорит, что поле меняют только методы класса.",
    S6,
    [("залог не берётся", S6.replace("        return super().deposit() + 2000", "        return super().deposit()")),
     ("занятый инструмент выдаётся снова", S6.replace('        if not self.available:\n            return f"busy ({self._renter})"\n', "")),
     ("возврат не освобождает", S6.replace("        self._renter = None\n\n\nclass", "        pass\n\n\nclass"))],
    [SUPER, ("re:@property", "Сделай available свойством через @property."), ("collection:dict", "Храни инструменты в словаре по названию."),
     ("collection:list", "Свободные инструменты собери в список.")],
))
