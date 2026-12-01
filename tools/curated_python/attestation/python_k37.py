"""Аттестация Python: атрибуты класса, без наследования."""
from build import OutputTask


def task(slug, title, given, example, hidden, intro, steps, solution, wrong, attr):
    cls = {"rate": "Workshop", "count": "Ticket", "limit": "Parcel", "goal": "Team",
           "hours_per_day": "Lamp", "water": "Garden"}[attr]
    attrs = [attr, "total"] if cls == "Team" else [attr]
    return OutputTask(
        skill="PY_CLASS_ATTRIBUTES", difficulty=3, slug=slug, title=title,
        given=given, variants=[example], hidden=hidden, intro=intro,
        steps=[f"Атрибуты класса {', '.join(attrs)} объяви непосредственно в теле класса {cls}."] + steps,
        hint="Общее значение запиши в теле класса. При изменении общего значения обращайся к нему через имя класса.",
        solution=solution, wrong=wrong, constructs=["class"],
        must_use=[("ClassDef", "Опиши класс.")] + [
            (f"classattr:{cls}:{name}", f"Запиши {name} непосредственно в теле класса {cls}.")
            for name in attrs
        ],
    )


S1 = '''class Workshop:
    rate = 20

    def __init__(self, name, hours):
        self.name = name
        self.hours = hours

    def cost(self):
        return self.hours * self.rate

jobs = []
for i in range(len(names)):
    jobs.append(Workshop(names[i], hours[i]))
for job in jobs:
    print(job.name, job.cost())
Workshop.rate = new_rate
print("New rate:", Workshop.rate)
total = 0
for job in jobs:
    price = job.cost()
    print(job.name, price)
    total += price
print("Total:", total)
'''
S2 = '''class Ticket:
    count = 0

    def __init__(self, name, seats):
        self.name = name
        self.seats = seats
        Ticket.count += seats

    def label(self):
        if self.seats >= 3:
            return "Group"
        return "Regular"

for i in range(len(names)):
    ticket = Ticket(names[i], seats[i])
    print(ticket.name, ticket.label(), Ticket.count)
print("Seats:", Ticket.count)
'''
S3 = '''class Parcel:
    limit = 10

    def __init__(self, name, weight):
        self.name = name
        self.weight = weight

    def extra(self):
        if self.weight > self.limit:
            return self.weight - self.limit
        return 0

parcels = []
for i in range(len(names)):
    parcels.append(Parcel(names[i], weights[i]))
for parcel in parcels:
    print(parcel.name, parcel.extra())
Parcel.limit = new_limit
print("Limit:", Parcel.limit)
total = 0
for parcel in parcels:
    extra = parcel.extra()
    print(parcel.name, extra)
    total += extra
print("Extra:", total)
'''
S4 = '''class Team:
    goal = 100
    total = 0

    def __init__(self, name):
        self.name = name
        self.points = 0

    def add(self, points):
        self.points += points
        Team.total += points

team = Team(team_name)
for points in rounds:
    team.add(points)
    print(team.name, team.points, Team.total)
if Team.total >= Team.goal:
    print("Goal reached")
else:
    print("Need:", Team.goal - Team.total)
'''
S5 = '''class Lamp:
    hours_per_day = 8

    def __init__(self, name, days):
        self.name = name
        self.days = days

    def hours(self):
        return self.days * self.hours_per_day

lamps = []
for i in range(len(names)):
    lamps.append(Lamp(names[i], days[i]))
lamps[0].hours_per_day = personal
Lamp.hours_per_day = common
for lamp in lamps:
    print(lamp.name, lamp.hours())
print("Common:", Lamp.hours_per_day)
'''
S6 = '''class Garden:
    water = 4

    def __init__(self, name, plants):
        self.name = name
        self.plants = plants

    def need(self):
        return self.plants * self.water

gardens = []
for i in range(len(names)):
    gardens.append(Garden(names[i], plants[i]))
total = 0
for garden in gardens:
    need = garden.need()
    total += need
    print(garden.name, need)
print("Total:", total)
if total <= supply:
    print("Enough")
else:
    print("Short:", total - supply)
'''

TASKS = [
 task("py-att37-workshop-rate", "Расценки мастерской", ["names", "hours", "new_rate"],
      {"names": '["Clock", "Radio"]', "hours": "[2, 4]", "new_rate": "30"},
      [{"names": '["Lamp"]', "hours": "[0]", "new_rate": "5"}, {"names": '["Bike", "Box", "Fan"]', "hours": "[3, 1, 5]", "new_rate": "7"}, {"names": '["Toy", "Drum"]', "hours": "[1, 8]", "new_rate": "20"}],
      "Заказы мастерской: названия `names = {names}`, часы `hours = {hours}`, новая общая ставка `new_rate = {new_rate}`. Списки одинаковой длины.",
      ["Создай класс `Workshop` с атрибутом класса `rate = 20`. В объекте храни название и часы; метод `cost` возвращает часы, умноженные на общую ставку.", "Создай объекты для всех заказов и выведи для каждого название и стоимость через пробел.", "Измени `Workshop.rate` на `new_rate`, выведи `New rate: <rate>`, снова выведи стоимость каждого заказа и строку `Total: <total>`."],
      S1, [("использует старую ставку", S1.replace("self.hours * self.rate", "self.hours * 20")), ("считает сумму часов вместо стоимости", S1.replace("total += price", "total += job.hours"))], "rate"),
 task("py-att37-theatre-seats", "Места в театре", ["names", "seats"],
      {"names": '["Ann", "Bob", "Kim"]', "seats": "[2, 3, 1]"},
      [{"names": '["Eva"]', "seats": "[3]"}, {"names": '["Max", "Lee"]', "seats": "[1, 5]"}, {"names": '["Joe", "Amy", "Tom"]', "seats": "[4, 2, 3]"}],
      "Бронирования: имена `names = {names}` и число мест `seats = {seats}`. Списки одинаковой длины, мест не меньше одного.",
      ["Создай `Ticket` с атрибутом класса `count = 0`. При создании билет сохраняет имя и число мест и увеличивает общий `Ticket.count` на число мест.", "Метод `label` возвращает `Group`, если мест не меньше трёх, иначе `Regular`.", "Создавай билеты по порядку и после каждого выводи имя, результат `label` и текущий общий счётчик через пробел. В конце выведи `Seats: <count>`."],
      S2, [("считает билеты, а не места", S2.replace("Ticket.count += seats", "Ticket.count += 1")), ("не включает три места в группу", S2.replace("self.seats >= 3", "self.seats > 3"))], "count"),
 task("py-att37-parcel-limit", "Вес посылок", ["names", "weights", "new_limit"],
      {"names": '["Book", "Tools"]', "weights": "[10, 15]", "new_limit": "12"},
      [{"names": '["Box"]', "weights": "[0]", "new_limit": "0"}, {"names": '["A", "B"]', "weights": "[5, 7]", "new_limit": "5"}, {"names": '["C", "D", "E"]', "weights": "[20, 1, 11]", "new_limit": "8"}],
      "Посылки: `names = {names}`, их вес `weights = {weights}` и новый бесплатный предел `new_limit = {new_limit}`. Списки одинаковой длины.",
      ["Создай `Parcel` с атрибутом класса `limit = 10`. Объект хранит название и вес; метод `extra` возвращает превышение веса над пределом или 0, если превышения нет.", "Создай объекты и выведи название и превышение каждого через пробел.", "Измени общий предел на `new_limit`, выведи `Limit: <limit>`, заново выведи название и превышение каждой посылки и `Extra: <total>`."],
      S3, [("использует старый предел", S3.replace("self.limit", "10")), ("суммирует вес вместо превышения", S3.replace("total += extra", "total += parcel.weight"))], "limit"),
 task("py-att37-team-goal", "Очки команды", ["team_name", "rounds"],
      {"team_name": '"Foxes"', "rounds": "[20, 30, 50]"},
      [{"team_name": '"Owls"', "rounds": "[]"}, {"team_name": '"Bears"', "rounds": "[25, 74]"}, {"team_name": '"Wolves"', "rounds": "[100, 5]"}],
      "Команда `team_name = {team_name}` получает очки по раундам `rounds = {rounds}`; очки неотрицательны.",
      ["Создай `Team` с атрибутами класса `goal = 100` и `total = 0`. Объект хранит имя и личные очки, сначала ноль.", "Метод `add(points)` прибавляет очки к личным и к общему `Team.total`. Создай одну команду и добавляй очки каждого раунда, выводя после каждого имя, личные очки и общий счётчик через пробел.", "Если общий счётчик не меньше цели, выведи `Goal reached`, иначе `Need: <missing>`."],
      S4, [("не включает равенство цели", S4.replace("Team.total >= Team.goal", "Team.total > Team.goal")), ("не накапливает очки", S4.replace("Team.total += points", "Team.total = points"))], "goal"),
 task("py-att37-lamp-schedule", "Расписание ламп", ["names", "days", "personal", "common"],
      {"names": '["Hall", "Desk"]', "days": "[3, 5]", "personal": "2", "common": "6"},
      [{"names": '["A", "B"]', "days": "[0, 4]", "personal": "9", "common": "3"}, {"names": '["C", "D", "E"]', "days": "[1, 2, 3]", "personal": "5", "common": "7"}, {"names": '["F"]', "days": "[6]", "personal": "1", "common": "10"}],
      "Лампы `names = {names}` работают указанное число дней `days = {days}`. Для первой лампы задана своя длительность `personal = {personal}`, новая общая — `common = {common}`. Списки одинаковой длины и не пусты.",
      ["Создай `Lamp` с атрибутом класса `hours_per_day = 8`. Объект хранит имя и дни; метод `hours` возвращает дни, умноженные на его длительность в день.", "Создай объекты, присвой первой лампе собственный `hours_per_day = personal`, затем измени `Lamp.hours_per_day` на `common`.", "Выведи для каждой лампы имя и результат `hours()` через пробел, затем `Common: <hours>`."],
      S5, [("меняет общий атрибут вместо личного", S5.replace("lamps[0].hours_per_day = personal", "Lamp.hours_per_day = personal")), ("всегда берёт атрибут класса", S5.replace("self.days * self.hours_per_day", "self.days * Lamp.hours_per_day"))], "hours_per_day"),
 task("py-att37-garden-water", "Полив теплиц", ["names", "plants", "supply"],
      {"names": '["North", "South"]', "plants": "[5, 3]", "supply": "32"},
      [{"names": '[]', "plants": "[]", "supply": "0"}, {"names": '["East"]', "plants": "[4]", "supply": "15"}, {"names": '["A", "B"]', "plants": "[0, 2]", "supply": "20"}],
      "Теплицы `names = {names}` содержат `plants = {plants}` растений; запас воды `supply = {supply}` литров. Списки одинаковой длины.",
      ["Создай `Garden` с атрибутом класса `water = 4`: столько литров нужно на одно растение. Объект хранит имя и число растений; метод `need` возвращает потребность в воде.", "Создай объекты, выведи имя и потребность каждой теплицы через пробел и строку `Total: <total>`.", "Если воды достаточно, включая равенство, выведи `Enough`; иначе выведи `Short: <missing>`."],
      S6, [("равенство считает нехваткой", S6.replace("total <= supply", "total < supply")), ("суммирует растения вместо литров", S6.replace("total += need", "total += garden.plants"))], "water"),
]
