"""Пробная аттестация: атрибуты класса Python."""
from build import OutputTask

S1 = '''class Locker:
    next_number = 1

    def __init__(self, name, days):
        self.name = name
        self.days = days
        self.number = Locker.next_number
        Locker.next_number += 1

    def fee(self):
        if self.days <= 2:
            return 0
        return (self.days - 2) * 15

for i in range(len(names)):
    locker = Locker(names[i], days[i])
    print(locker.number, locker.name, locker.fee())
print("Next:", Locker.next_number)
'''
S2 = '''class Recipe:
    portion = 100

    def __init__(self, name, guests):
        self.name = name
        self.guests = guests

    def flour(self):
        return self.guests * self.portion

recipes = []
for i in range(len(names)):
    recipes.append(Recipe(names[i], guests[i]))
Recipe.portion = portion
bags = 0
for recipe in recipes:
    flour = recipe.flour()
    print(recipe.name, flour)
    bags += (flour + 999) // 1000
print("Bags:", bags)
'''

TASKS = [
    OutputTask(
        skill="PY_CLASS_ATTRIBUTES", difficulty=3, slug="py-practice37-locker-numbers", title="Номера камер хранения",
        given=["names", "days"], variants=[{"names": '["Ada", "Ben", "Kim"]', "days": "[1, 2, 5]"}],
        hidden=[{"names": '[]', "days": "[]"}, {"names": '["Eva"]', "days": "[3]"},
                {"names": '["Lee", "Tom"]', "days": "[0, 8]"}],
        intro="Клиенты `names = {names}` оставили вещи на число дней из `days = {days}`. Списки одинаковой длины, дни неотрицательны.",
        steps=["Создай `Locker` и объяви непосредственно в его теле атрибут класса `next_number = 1`.",
               "При создании объект сохраняет имя и число дней, получает номер из `Locker.next_number`, затем увеличивает общий счётчик на 1.",
               "Метод `fee` возвращает плату: первые два дня бесплатны, каждый следующий стоит 15 рублей.",
               "Создавай камеры по порядку и выводи номер, имя и плату через пробел. В конце выведи `Next: <number>` — номер следующей камеры."],
        hint="Сначала сохрани текущий номер в объекте, затем увеличь атрибут через имя класса.", solution=S1,
        wrong=[("увеличивает номер до выдачи", S1.replace("        self.number = Locker.next_number\n        Locker.next_number += 1", "        Locker.next_number += 1\n        self.number = Locker.next_number")),
               ("плата начисляется со второго дня", S1.replace("self.days <= 2", "self.days <= 1").replace("self.days - 2", "self.days - 1"))],
        constructs=["class", "for"], must_use=[("classattr:Locker:next_number", "Объяви next_number в теле Locker.")],
    ),
    OutputTask(
        skill="PY_CLASS_ATTRIBUTES", difficulty=3, slug="py-practice37-recipe-flour", title="Мука для блюд",
        given=["names", "guests", "portion"], variants=[{"names": '["Bread", "Cake"]', "guests": "[5, 3]", "portion": "250"}],
        hidden=[{"names": '[]', "guests": "[]", "portion": "200"},
                {"names": '["Pie", "Roll"]', "guests": "[4, 0]", "portion": "250"},
                {"names": '["Bun", "Loaf", "Tart"]', "guests": "[1, 5, 7]", "portion": "120"}],
        intro="Блюда `names = {names}` рассчитаны на число гостей из `guests = {guests}`. На одного гостя потребуется `portion = {portion}` граммов муки. Списки одинаковой длины.",
        steps=["Создай `Recipe` и объяви непосредственно в теле класса `portion = 100`. Объект хранит название и число гостей; метод `flour` возвращает число гостей, умноженное на текущую норму муки на гостя.",
               "Создай объекты для всех блюд, затем измени общую норму `Recipe.portion` на `portion`.",
               "Для каждого блюда выведи его название и потребность в граммах через пробел. Для каждого блюда отдельно закупают целые пакеты по 1000 г: округляй его потребность вверх до целого числа пакетов; нулю соответствует ноль пакетов.",
               "Выведи `Bags: <count>` — сумму пакетов для всех блюд."],
        hint="Метод может брать норму через `self.portion`. Пакеты считай отдельно для каждого блюда, например `(grams + 999) // 1000`.", solution=S2,
        wrong=[("метод использует старую норму", S2.replace("self.guests * self.portion", "self.guests * 100")),
               ("округляет пакеты вниз", S2.replace("(flour + 999) // 1000", "flour // 1000"))],
        constructs=["class", "for"], must_use=[("classattr:Recipe:portion", "Объяви portion в теле Recipe.")],
    ),
]
