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
    'Обработай заказы аптеки по очереди. Для каждого покупателя сообщи, состоялась ли продажа. После всех заказов покажи, сколько упаковок каждого лекарства осталось.\n\nВ `catalog` каждая запись содержит название, цену одной упаковки, начальный запас и признак «нужен рецепт». Названия уникальны. В `orders` для каждого заказа указаны название, число упаковок и признак «у покупателя есть рецепт». Это два разных признака.',
    [
        'Создай класс `Medicine`. Объект хранит название, цену упаковки и текущий остаток. Метод `allowed(has_rx)` для обычного лекарства всегда возвращает `True`.',
        'Создай наследника `RxMedicine`. В его методе `allowed` вызови `super().allowed(has_rx)` и дополнительно потребуй рецепт. Для продажи должны выполняться оба условия.',
        'В `Medicine.sell(qty, has_rx)` сначала проверь разрешение на продажу. Если его нет, верни `need prescription`. Затем проверь запас. Если запрошено больше, чем есть, верни `only <остаток>`. В обоих случаях запас сохраняется.',
        'Если продажа разрешена и упаковок хватает, уменьши остаток на `qty` и верни `sold <количество> for <сумма>`. Сумма равна цене упаковки, умноженной на количество. Частичных продаж нет.',
        'Создай словарь по названиям. Для рецептурных лекарств используй `RxMedicine`, для остальных — `Medicine`. Обрабатывай все заказы одного лекарства через один и тот же объект, чтобы учитывать прошлые продажи.',
        'На каждый заказ выведи `<название>: <результат sell>`. Если названия нет в словаре, выведи `<название>: unknown` и добавь его во множество неизвестных названий.',
        'В порядке каталога выведи `Left <название>: <остаток>` для каждого лекарства, включая те, которые никто не покупал. Заверши строкой `Unknown names: <число разных неизвестных названий>`.',
    ],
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
    'Обнови рейтинг участников клуба по результатам партий и определи лидера. Результат каждой партии сразу меняет рейтинги, с которыми игроки начинают следующую.\n\nВ `members` каждый участник указан один раз в виде `(имя, рейтинг, звание)`. Звание `"master"` означает мастера, `"none"` — обычного игрока. В `games` первым указан победитель, вторым — проигравший. В записях могут встречаться гости.',
    [
        'Если список участников пуст, заверши обработку без вывода, даже если в журнале есть партии.',
        'Создай класс `Player` с именем и свойством `rating` через `@property`. В сеттере заменяй любое значение ниже 100 на 100. Это правило действует при создании игрока и при каждом изменении рейтинга.',
        'Метод `Player.gain()` возвращает 20. Создай наследника `Master` и переопредели `gain()` так, чтобы он возвращал половину результата `super().gain()` целым числом.',
        'Собери словарь игроков по именам, выбрав класс по званию. Обходи партии по порядку. Если хотя бы одного игрока нет в словаре, выведи `Skip: <победитель> - <проигравший>` и оставь оба рейтинга как есть.',
        'Для остальных партий вызови `gain()` у победителя. Прибавь эти очки победителю и вычти столько же у проигравшего через свойство `rating`. Выведи `<победитель> +<очки>, <проигравший> -<очки>`. В строке укажи очки за партию целиком, даже если сеттер ограничил снижение рейтинга.',
        'Выведи `<имя>: <рейтинг>` для каждого участника в порядке `members`. Затем выведи `Leader: <имя>`. При равном максимальном рейтинге выбери того, кто раньше встречается в `members`.',
    ],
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
    'За день одну машину могли арендовать несколько раз, а другую — ни разу. Подготовь отчёт для сервиса каршеринга. Сначала покажи стоимость каждой поездки, затем дневную выручку каждой машины и в конце число машин без поездок.\n\n`cars` — список всех машин сервиса. В каждой паре указаны уникальный номер и тип двигателя. Для `"petrol"` минута стоит 8 рублей. Для `"electric"` минута стоит 6 рублей, и за каждую поездку дополнительно берут 30 рублей за зарядку.\n\n`trips` — журнал поездок в порядке их совершения. В каждой паре указаны номер машины и длительность поездки в минутах. Найди машину по номеру. Например, первая поездка `("E7", 20)` относится ко второй машине из `cars`. Номер из журнала может отсутствовать в парке.',
    [
        'Создай класс `Car` для бензиновой машины. У класса есть общий тариф `per_minute = 8`. Каждый объект хранит свой номер и свою выручку за день. В начале дня у каждой машины 0 рублей.',
        'Раздели расчёт и учёт поездки. Метод `cost(minutes)` возвращает стоимость одной поездки по формуле `minutes * self.per_minute`. Метод `drive(minutes)` вызывает `self.cost(minutes)`, один раз прибавляет полученную сумму к выручке этой машины и возвращает стоимость именно этой поездки.',
        'Создай наследника `ElectricCar` с тарифом `per_minute = 6`. Переопредели `cost(minutes)`. Вызови `super().cost(minutes)` и прибавь 30 рублей. Для электромобиля родительский метод возьмёт тариф 6 через `self.per_minute`. Метод `drive` можно унаследовать.',
        'По списку `cars` создай словарь. Ключ — номер машины, значение — один объект `Car` или `ElectricCar` нужного типа. Для всех поездок одного номера используй этот же объект, чтобы его выручка накапливалась.',
        'Пройди по `trips` в исходном порядке. Если номера нет в словаре, выведи `Unknown car <номер>` и переходи к следующей записи. В итогах такую машину не учитывай.',
        'Для известной машины вызови `drive(minutes)`, добавь её номер во множество использованных и выведи `<номер>: <минуты> min, <стоимость> rub`. Поездка длительностью 0 минут тоже считается поездкой. У электромобиля за неё взимают 30 рублей.',
        'После всех поездок пройди по машинам в порядке `cars`. Для каждой выведи `<номер> earned <выручка за день>`, включая машины с нулевой выручкой.',
        'Собери в список машины, чьи номера ни разу не попали во множество использованных. Выведи `Idle: <длина списка>`. В примере `E7` заработала 20 × 6 + 30 = 150 рублей за первую поездку и ещё 30 за вторую, всего 180. Только `B2` ни разу не выезжала.',
    ],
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
    'Дом творчества принимает заявки по очереди. Для каждой заявки сообщи результат, а затем покажи стоимость и заполненность каждого кружка. В конце посчитай, сколько разных детей получили хотя бы одно место.\n\nВ `offers` указаны название кружка, общее число мест и признак спортивного кружка. Названия уникальны. В `requests` каждая пара содержит имя ребёнка и название существующего кружка. Ребёнок может посещать несколько разных кружков.',
    [
        'Создай класс `Club` с атрибутом класса `fee = 1000`. У каждого объекта должны быть название, вместимость и собственный пустой список записанных детей.',
        'В методе `join(student)` сначала проверь, записан ли ребёнок именно в этот кружок. Если да, верни `already`, даже когда кружок заполнен. Если ребёнок новый, но мест нет, верни `full`. Иначе добавь его в список и верни `joined`.',
        'Метод `Club.price()` возвращает `self.fee`. В наследнике `SportClub` задай `fee = 1500` и переопредели `price()`. Прибавь 200 рублей за форму к `super().price()`. В отчёте спортивный кружок стоит 1700 рублей за одного ребёнка.',
        'Собери словарь кружков по названию. Для спортивного кружка создай `SportClub`, для остальных — `Club`. Обработай заявки в исходном порядке и для каждой выведи `<ребёнок> -> <кружок>: <результат join>`.',
        'Если результат равен `joined`, добавь имя ребёнка в общее множество. Например, Анна может занять по одному месту в двух кружках, но в общем числе детей учитывается один раз.',
        'В порядке `offers` выведи `<название> (<цена> rub): <занято>/<всего мест>` для каждого кружка. Затем выведи `Enrolled students: <число разных записанных детей>`.',
    ],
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
    'На даче одна культура может расти сразу на нескольких участках. Подсчитай общий урожай каждой культуры в килограммах и определи, какой культуры собрали больше всего.\n\nКаждая запись в `plots` содержит тип участка, название культуры и размер. Для грядки `"bed"` и теплицы `"greenhouse"` размер означает площадь в квадратных метрах. Для сада `"orchard"` это количество деревьев.',
    [
        'Создай класс `Bed`. Объект хранит название культуры и площадь. Метод `harvest()` возвращает урожай всего участка из расчёта 2 кг с квадратного метра.',
        'Создай наследника `Greenhouse`. Переопредели `harvest()` и умножь результат `super().harvest()` на 3. Например, теплица площадью 3 м² даёт 18 кг.',
        'Создай самостоятельный класс `Orchard` с названием культуры и числом деревьев. Его метод `harvest()` возвращает по 15 кг за каждое дерево.',
        'Пройди по `plots` и для каждой записи добавь в список один объект нужного класса. Затем в отдельном общем цикле вызывай `harvest()` у каждого объекта без проверки его класса.',
        'В словаре складывай результаты для одинаковых культур. Например, в заготовке теплица даёт 18 кг помидоров, ещё 2 кг растут на грядке. Для `tomato` должна получиться одна строка с 20 кг.',
        'Выведи по алфавиту `<культура>: <сумма> kg` для каждой культуры. Затем выведи `Best: <культура>` для самого большого суммарного урожая. При равенстве выбери первую культуру по алфавиту. Если список участков пуст, выведи только `No harvest`.',
    ],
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
    'В пункте проката каждый инструмент есть в одном экземпляре. Обработай журнал выдач и возвратов в хронологическом порядке. В конце сообщи, какие инструменты можно взять прямо сейчас.\n\nВ `stock` для каждого инструмента указаны уникальное название, стоимость одного дня и признак электроинструмента. В `log` каждая запись содержит действие, название инструмента, имя клиента и число дней. Действие `"take"` означает попытку взять инструмент, `"back"` — возврат.',
    [
        'Создай класс `Tool`. Объект хранит название, цену за день и поле `_renter` с именем текущего клиента. Начальное значение `None` означает, что инструмент свободен. Реализуй свойство `available` через `@property`, чтобы оно возвращало `True` для свободного инструмента.',
        'В `Tool` метод `deposit()` возвращает 0. Создай наследника `PowerTool` и переопредели `deposit()`, прибавив 2000 рублей к `super().deposit()`. Залог берут один раз за каждую успешную выдачу независимо от числа дней.',
        'В `take(person, days)` для занятого инструмента верни `busy (<текущий клиент>)`. Сохрани прежнего арендатора. Если инструмент свободен, запомни нового клиента, умножь число дней на цену за день и прибавь залог. Верни строку `<сумма> rub`.',
        'Метод `give_back()` сбрасывает `_renter` в `None`. С этого момента инструмент снова можно выдать.',
        'Создай словарь по названиям, выбрав для каждого инструмента `Tool` или `PowerTool`. Для всех записей журнала с одинаковым названием используй один и тот же объект.',
        'При `"take"` вызови `take` и выведи `<клиент> takes <инструмент>: <результат take>`. При `"back"` вызови `give_back()` и выведи `<инструмент> returned`. Имя и дни в записи возврата можно игнорировать.',
        'В конце собери свободные инструменты в список в порядке `stock`. Выведи `Free: <названия через запятую с пробелом>`. Если список пуст, выведи `Free: none`.',
    ],
    "Свойство читается без скобок: `tool.available`. Подчёркивание в `_renter` говорит, что поле меняют только методы класса.",
    S6,
    [("залог не берётся", S6.replace("        return super().deposit() + 2000", "        return super().deposit()")),
     ("занятый инструмент выдаётся снова", S6.replace('        if not self.available:\n            return f"busy ({self._renter})"\n', "")),
     ("возврат не освобождает", S6.replace("        self._renter = None\n\n\nclass", "        pass\n\n\nclass"))],
    [SUPER, ("re:@property", "Сделай available свойством через @property."), ("collection:dict", "Храни инструменты в словаре по названию."),
     ("collection:list", "Свободные инструменты собери в список.")],
))
