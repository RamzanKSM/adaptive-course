"""Аттестация Java K40: выбор коллекции."""
from java_tasks import JavaOutputTask
from topics_java.t51_collection_selection import uses_collections


def task(slug, title, intro, instructions, data, hidden, solution, wrong, collection, allowed, hint):
    return JavaOutputTask(
        skill="COLLECTION_SELECTION", difficulty=3, slug=slug, title=title,
        given=[("int[]", "data")], variants=[{"data": data}], hidden=[{"data": x} for x in hidden],
        intro=intro,
        steps=[instructions, "Данные обрабатывай по порядку, выводи значения в указанном формате; пустой массив тоже допустим."],
        hint=hint, solution=solution, wrong=wrong,
        checks=uses_collections((allowed, "Для хранения данных выбери подходящую коллекцию " + collection)),
    )

TASKS = []
TASKS.append(task(
    'java-practice40-garden',
    'Посевные участки',
    'В `data` перечислены номера участков, на которые выезжали садоводы.',
    'Собери номера без повторов в LinkedHashSet, сохранив порядок первого посещения. Выведи `Unique: ` и количество, затем каждый номер отдельной строкой `Plot: ` и номер.',
    '{7, 2, 7, 5}',
    ['{}', '{4, 4}', '{9, 3, 1}'],
    'Set<Integer> plots = new LinkedHashSet<>();\nfor (int x : data) plots.add(x);\nSystem.out.println("Unique: " + plots.size());\nfor (int x : plots) System.out.println("Plot: " + x);',
    [('сортирует участки', 'Set<Integer> plots = new TreeSet<>();\nfor (int x : data) plots.add(x);\nSystem.out.println("Unique: " + plots.size());\nfor (int x : plots) System.out.println("Plot: " + x);'), ('считает все поездки', 'Set<Integer> plots = new LinkedHashSet<>();\nfor (int x : data) plots.add(x);\nSystem.out.println("Unique: " + data.length);\nfor (int x : plots) System.out.println("Plot: " + x);')],
    'LinkedHashSet',
    ('java/util/LinkedHashSet',),
    'Множество устраняет повторы; LinkedHashSet сохраняет порядок первого добавления.'
))

TASKS.append(task(
    'java-practice40-music',
    'Прослушивания альбомов',
    'В `data` находятся коды альбомов в порядке прослушивания.',
    'Подсчитай частоту каждого кода в Map: допускаются HashMap, LinkedHashMap и TreeMap. Затем перебери исходный массив по порядку и выведи только те коды, которые встретились ровно один раз: `Once: ` и код. В конце выведи `Single albums: ` и их число.',
    '{4, 9, 4, 2, 7, 2}',
    ['{}', '{1}', '{3, 3}', '{8, 1, 2}'],
    'Map<Integer, Integer> counts = new HashMap<>();\nfor (int x : data) counts.put(x, counts.getOrDefault(x, 0) + 1);\nint single = 0;\nfor (int x : data) {\n    if (counts.get(x) == 1) { System.out.println("Once: " + x); single++; }\n}\nSystem.out.println("Single albums: " + single);',
    [('все коды считаются одиночными', 'Map<Integer, Integer> counts = new HashMap<>();\nfor (int x : data) counts.put(x, 1);\nint single = 0;\nfor (int x : data) {\n    if (counts.get(x) == 1) { System.out.println("Once: " + x); single++; }\n}\nSystem.out.println("Single albums: " + single);'), ('выбирает повторы', 'Map<Integer, Integer> counts = new HashMap<>();\nfor (int x : data) counts.put(x, counts.getOrDefault(x, 0) + 1);\nint single = 0;\nfor (int x : data) {\n    if (counts.get(x) > 1) { System.out.println("Once: " + x); single++; }\n}\nSystem.out.println("Single albums: " + single);')],
    'Map',
    ('java/util/HashMap', 'java/util/LinkedHashMap', 'java/util/TreeMap'),
    'В Map удобно связать код альбома с количеством его прослушиваний.'
))

# Проверяем отказ решению с тем же выводом, но без требуемого множества.
TASKS[0].wrong.append(("правильный вывод через список вместо множества", """List<Integer> plots = new ArrayList<>();
for (int x : data) if (!plots.contains(x)) plots.add(x);
System.out.println("Unique: " + plots.size());
for (int x : plots) System.out.println("Plot: " + x);"""))
