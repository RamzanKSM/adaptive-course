"""Аттестация: выбор и применение коллекций без тем после K47."""
from build import OutputTask


def make(slug, title, given, sample, hidden, intro, steps, solution, errors):
    return OutputTask(skill="PY_COLLECTION_SELECTION", difficulty=3, slug=slug, title=title,
                      given=given, variants=[sample], hidden=hidden, intro=intro, steps=steps,
                      hint="Выбери коллекции по назначению: порядок и повторы хранит список, уникальность — множество, поиск по ключу — словарь.",
                      solution=solution, wrong=errors)


S1 = '''prices = {}
for code, price in catalog:
    prices[code] = price
seen = set()
total = 0
for code in orders:
    if code in prices:
        print(code, prices[code])
        total += prices[code]
        seen.add(code)
    else:
        print(code, "unknown")
print("Total:", total)
print("Products:", len(seen))
'''
S2 = '''members = {}
for team, name in registrations:
    if team not in members:
        members[team] = []
    members[team].append(name)
for team in members:
    print(team + ": " + ", ".join(members[team]))
print("Teams:", len(members))
'''
S3 = '''visited = set()
first = []
for station in route:
    if station not in visited:
        first.append(station)
        visited.add(station)
print("Route:", len(route))
for station in first:
    print(station)
print("Unique:", len(visited))
'''
S4 = '''stock = {}
for name, amount in deliveries:
    if name not in stock:
        stock[name] = 0
    stock[name] += amount
for name, amount in requests:
    if name not in stock:
        print(name, "missing")
    elif stock[name] >= amount:
        stock[name] -= amount
        print(name, "issued", stock[name])
    else:
        print(name, "short", stock[name])
'''
S5 = '''scores = {}
order = []
for name, points in rounds:
    if name not in scores:
        scores[name] = 0
        order.append(name)
    scores[name] += points
for name in order:
    print(name, scores[name])
if len(order) == 0:
    print("No players")
else:
    best = order[0]
    for name in order:
        if scores[name] > scores[best]:
            best = name
    print("Winner:", best)
'''
S6 = '''allowed = set(known)
read = set()
accepted = []
for code in scans:
    if code not in allowed:
        print(code, "invalid")
    elif code in read:
        print(code, "repeat")
    else:
        read.add(code)
        accepted.append(code)
        print(code, "accepted")
print("Accepted:", len(accepted))
for code in accepted:
    print(code)
'''

TASKS = [
 make("py-att47-cafe-orders", "Заказы кофейни", ["catalog", "orders"],
      {"catalog": '[("tea", 40), ("bun", 25)]', "orders": '["bun", "tea", "bun", "juice"]'},
      [{"catalog": '[]', "orders": '["water"]'}, {"catalog": '[("x", 0), ("y", 7)]', "orders": '["x", "x", "y"]'}, {"catalog": '[("a", 3)]', "orders": '[]'}],
      "В каталоге `catalog = {catalog}` каждая пара — уникальный код и цена. В `orders = {orders}` — коды заказанных товаров по порядку.",
      ["Собери словарь цен по коду. Для каждого заказа выведи код и цену через пробел, а для неизвестного кода — код и `unknown`.", "Выведи `Total: <sum>` — сумму всех известных заказов с повторами, и `Products: <count>` — число разных известных заказанных кодов. Для уникальных кодов используй множество."],
      S1, [("суммирует только первый заказ каждого товара", S1.replace("        total += prices[code]", "        if code not in seen:\n            total += prices[code]")), ("считает все заказы, а не разные товары", S1.replace('len(seen)', 'len(orders)'))]),
 make("py-att47-festival-groups", "Группы фестиваля", ["registrations"],
      {"registrations": '[("Art", "Mia"), ("Music", "Leo"), ("Art", "Mia"), ("Art", "Sam")]'},
      [{"registrations": '[]'}, {"registrations": '[("Z", "A"), ("A", "B"), ("Z", "C")]'}, {"registrations": '[("One", "A"), ("One", "B"), ("One", "A")]'}],
      "Регистрации `registrations = {registrations}` состоят из названия группы и имени. Повторная запись имени тоже считается отдельной регистрацией.",
      ["Сгруппируй имена в словаре: ключ — группа, значение — список имён в порядке записей с повторами.", "Выведи группы в порядке первого появления: `Art: Mia, Sam`. В конце выведи `Teams: <count>` — число групп."],
      S2, [("перезаписывает предыдущие имена", S2.replace('    members[team].append(name)', '    members[team] = [name]')), ("печатает группы по алфавиту", S2.replace('for team in members:', 'for team in sorted(members):'))]),
 make("py-att47-route-first", "Маршрут экспедиции", ["route"],
      {"route": '["Hill", "Lake", "Hill", "Cave", "Lake"]'},
      [{"route": '[]'}, {"route": '["Z", "A", "Z", "B"]'}, {"route": '["Camp", "Camp", "Camp"]'}],
      "В `route = {route}` записаны остановки экспедиции в порядке посещения, включая повторные.",
      ["Выведи `Route: <count>` — число всех остановок с повторами.", "С помощью множества отслеживай уже встреченные остановки и сохрани в список только первые посещения, сохранив порядок. Выведи каждое название с отдельной строки.", "Выведи `Unique: <count>` — число разных остановок."],
      S3, [("берёт только последние посещения", S3.replace('for station in route:', 'for station in route[::-1]:')), ("считает повторные остановки уникальными", S3.replace('len(visited)', 'len(route)'))]),
 make("py-att47-warehouse", "Выдача со склада", ["deliveries", "requests"],
      {"deliveries": '[("bolt", 3), ("nut", 2), ("bolt", 4)]', "requests": '[("bolt", 7), ("nut", 3), ("pin", 1)]'},
      [{"deliveries": '[]', "requests": '[("a", 0)]'}, {"deliveries": '[("a", 2), ("a", 3)]', "requests": '[("a", 5), ("a", 1)]'}, {"deliveries": '[("x", 0), ("y", 8)]', "requests": '[("x", 0), ("y", 2), ("y", 6)]'}],
      "Поступления `deliveries = {deliveries}` — пары название и количество, одно название может встретиться несколько раз. Заявки `requests = {requests}` идут по порядку; количества неотрицательны.",
      ["Собери словарь остатков: поступления одного товара складываются.", "Для каждой заявки выведи название и `missing`, если товара не было в поступлениях. Если остатка достаточно, выдай запрошенное количество, выведи название, `issued` и новый остаток через пробел. Иначе остаток не меняй и выведи название, `short` и остаток. Нулевой остаток тоже означает, что товар известен."],
      S4, [("заменяет прежнее поступление", S4.replace('stock[name] += amount', 'stock[name] = amount')), ("не разрешает выдать весь остаток", S4.replace('stock[name] >= amount', 'stock[name] > amount'))]),
 make("py-att47-tournament-scores", "Турнир по раундам", ["rounds"],
      {"rounds": '[("Zoe", 5), ("Amy", 8), ("Zoe", 3)]'},
      [{"rounds": '[]'}, {"rounds": '[("A", 0), ("B", 2), ("A", 3)]'}, {"rounds": '[("X", -2), ("Y", -1), ("X", 1)]'}],
      "В `rounds = {rounds}` каждая пара содержит имя игрока и целые очки за раунд. Игрок может встречаться несколько раз.",
      ["Суммируй очки в словаре по имени и храни порядок первого появления имён в списке. Выведи имя и сумму через пробел в этом порядке.", "Выведи `Winner: <name>` для игрока с наибольшей суммой; при равенстве побеждает встретившийся раньше. Если записей нет, выведи `No players`."],
      S5, [("заменяет сумму последним раундом", S5.replace('scores[name] += points', 'scores[name] = points')), ("при равенстве выбирает последнего", S5.replace('scores[name] > scores[best]', 'scores[name] >= scores[best]'))]),
 make("py-att47-exhibition-scans", "Билеты выставки", ["known", "scans"],
      {"known": '["A", "B"]', "scans": '["B", "X", "A", "B"]'},
      [{"known": '[]', "scans": '["A", "A"]'}, {"known": '["Q"]', "scans": '["Q", "Q", "Q"]'}, {"known": '["A", "B", "C"]', "scans": '["C", "A", "B"]'}],
      "Известные коды билетов `known = {known}` уникальны. В `scans = {scans}` — попытки прохода по порядку.",
      ["Используй множество известных кодов и множество уже принятых. Для каждой попытки выведи код и через пробел: `invalid` для неизвестного, `repeat` для уже принятого, иначе `accepted`.", "Сохраняй принятые коды в список в порядке первого прохода. Выведи `Accepted: <count>`, затем каждый принятый код отдельной строкой."],
      S6, [("принимает повторный билет", S6.replace('elif code in read:', 'elif code not in allowed:')), ("теряет порядок прохода", S6.replace('for code in accepted:', 'for code in sorted(accepted):'))]),
]

# A structurally valid solution must actually create and use the collections required by each statement.
COLLECTIONS = [("dict", "set"), ("dict", "list"), ("set", "list"), ("dict",),
               ("dict", "list"), ("set", "list")]
MUTANTS = [
    S1.replace('seen = set()', 'seen = []').replace('        seen.add(code)', '        if code not in seen:\n            seen.append(code)'),
    '''teams = []
names = []
for team, name in registrations:
    if team not in teams:
        teams.append(team)
        names.append([])
    names[teams.index(team)].append(name)
for i in range(len(teams)):
    print(teams[i] + ": " + ", ".join(names[i]))
print("Teams:", len(teams))
''',
    S3.replace('visited = set()', 'visited = []').replace('visited.add(station)', 'visited.append(station)'),
    '''names = []
amounts = []
for name, amount in deliveries:
    if name not in names:
        names.append(name)
        amounts.append(0)
    i = names.index(name)
    amounts[i] += amount
for name, amount in requests:
    if name not in names:
        print(name, "missing")
    else:
        i = names.index(name)
        if amounts[i] >= amount:
            amounts[i] -= amount
            print(name, "issued", amounts[i])
        else:
            print(name, "short", amounts[i])
''',
    '''order = []
scores = []
for name, points in rounds:
    if name not in order:
        order.append(name)
        scores.append(0)
    i = order.index(name)
    scores[i] += points
for i in range(len(order)):
    print(order[i], scores[i])
if len(order) == 0:
    print("No players")
else:
    best = 0
    for i in range(len(order)):
        if scores[i] > scores[best]:
            best = i
    print("Winner:", order[best])
''',
    S6.replace('allowed = set(known)', 'allowed = list(known)').replace('read = set()', 'read = []').replace('read.add(code)', 'read.append(code)'),
]
for task, kinds, mutant in zip(TASKS, COLLECTIONS, MUTANTS):
    task.steps.append("Для требуемых коллекций используй литералы или конструкторы " +
                      ", ".join(kind + "()" for kind in kinds) +
                      ": сохрани каждую в отдельную переменную и используй в решении. "
                      "Вложенный список можно сохранить непосредственно по ключу словаря.")
    task.must_use.extend((f"collection:{kind}", f"Создай и используй коллекцию {kind} для работы с данными задачи.") for kind in kinds)
    task.wrong.append(("получает ответ без требуемой коллекции", mutant))
