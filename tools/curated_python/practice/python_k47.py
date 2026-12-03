"""Пробная аттестация Python: выбор коллекции."""
from build import OutputTask

S1 = '''authors = {}
for book, author in catalog:
    authors[book] = author
borrowed = set()
for book in requests:
    if book not in authors:
        print(book, "unknown")
    elif book in borrowed:
        print(book, "busy")
    else:
        borrowed.add(book)
        print(book, authors[book])
print("Borrowed:", len(borrowed))
'''
S2 = '''totals = {}
order = []
for day, amount in sales:
    if day not in totals:
        totals[day] = 0
        order.append(day)
    totals[day] += amount
for day in order:
    print(day, totals[day])
if len(order) == 0:
    print("No sales")
else:
    smallest = order[0]
    for day in order:
        if totals[day] < totals[smallest]:
            smallest = day
    print("Minimum:", smallest)
'''

TASKS = [
    OutputTask(skill="PY_COLLECTION_SELECTION", difficulty=3, slug="py-practice47-library-loans", title="Выдача книг",
        given=["catalog", "requests"], variants=[{"catalog": '[("B1", "Austen"), ("B2", "Verne")]', "requests": '["B2", "B1", "B2", "B3"]'}],
        hidden=[{"catalog": '[]', "requests": '["B1"]'}, {"catalog": '[("A", "Kim"), ("B", "Kim")]', "requests": '["A", "B", "A"]'}, {"catalog": '[("Q", "Lee")]', "requests": '[]'}],
        intro="Каталог `catalog = {catalog}` содержит пары уникального кода книги и имени автора. В `requests = {requests}` — запросы на выдачу, книги не возвращают.",
        steps=["Собери словарь авторов по коду, а для уже выданных книг используй множество кодов.",
               "Для каждого запроса по порядку выведи через пробел код и `unknown`, если книги нет в каталоге; код и `busy`, если её уже выдали; иначе код и автора, после чего отметь книгу выданной.",
               "В конце выведи `Borrowed: <count>` — число выданных книг."],
        hint="Автор ищется по ключу словаря, а наличие кода среди выданных проверяется во множестве.", solution=S1,
        wrong=[("не отмечает выдачу", S1.replace('        borrowed.add(book)', '        borrowed.add(author)'.replace('author', 'authors[book]'))),
               ("считает все запросы вместо выданных книг", S1.replace('len(borrowed)', 'len(requests)'))]),
    OutputTask(skill="PY_COLLECTION_SELECTION", difficulty=3, slug="py-practice47-daily-sales", title="Выручка по дням",
        given=["sales"], variants=[{"sales": '[("Fri", 7), ("Mon", 3), ("Fri", 2), ("Mon", 6)]'}],
        hidden=[{"sales": '[]'}, {"sales": '[("B", 10), ("A", 3), ("B", 1)]'}, {"sales": '[("Mon", 0), ("Tue", 0)]'}],
        intro="Продажи `sales = {sales}` — пары названия дня и целой неотрицательной суммы. День может встречаться несколько раз; записи идут по времени.",
        steps=["Сложи суммы каждого дня в словаре. В списке сохрани дни в порядке первого появления.",
               "Выведи каждый день и его сумму через пробел в этом порядке. Затем выведи `Minimum: <day>` — день с наименьшей суммой; при равенстве выбери встретившийся раньше.",
               "Если записей нет, выведи только `No sales`."],
        hint="При первом появлении дня добавь его в список и заведи нулевую сумму в словаре.", solution=S2,
        wrong=[("перезаписывает сумму дня", S2.replace('totals[day] += amount', 'totals[day] = amount')),
               ("при равенстве выбирает последний день", S2.replace('totals[day] < totals[smallest]', 'totals[day] <= totals[smallest]'))]),
]

COLLECTIONS = [("dict", "set"), ("dict", "list")]
MUTANTS = [
    S1.replace('borrowed = set()', 'borrowed = []').replace('borrowed.add(book)', 'borrowed.append(book)'),
    '''order = []
totals = []
for day, amount in sales:
    if day not in order:
        order.append(day)
        totals.append(0)
    totals[order.index(day)] += amount
for i in range(len(order)):
    print(order[i], totals[i])
if len(order) == 0:
    print("No sales")
else:
    smallest = 0
    for i in range(len(order)):
        if totals[i] < totals[smallest]:
            smallest = i
    print("Minimum:", order[smallest])
''',
]
for task, kinds, mutant in zip(TASKS, COLLECTIONS, MUTANTS):
    task.steps.append("Для требуемых коллекций используй литералы или конструкторы " +
                      ", ".join(kind + "()" for kind in kinds) +
                      ": сохрани каждую в отдельную переменную и используй в решении. "
                      "Вложенный список можно сохранить непосредственно по ключу словаря.")
    task.must_use.extend((f"collection:{kind}", f"Создай и используй коллекцию {kind} для работы с данными задачи.") for kind in kinds)
    task.wrong.append(("получает ответ без требуемой коллекции", mutant))
