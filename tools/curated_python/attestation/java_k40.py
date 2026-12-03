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
    'java-att40-bakery',
    'Заказы пекарни',
    'В `data` записаны номера булочек в порядке заказов; номера могут повторяться.',
    'Добавь все номера в список ArrayList или LinkedList, сохраняя повторы и порядок. Затем выведи заказы с последнего к первому: по строке `Order: ` и номеру. В конце выведи `Orders: ` и число заказов.',
    '{4, 2, 4, 7}',
    ['{}', '{8}', '{3, 3, 1}'],
    'List<Integer> orders = new ArrayList<>();\nfor (int x : data) orders.add(x);\nfor (int i = orders.size() - 1; i >= 0; i--) System.out.println("Order: " + orders.get(i));\nSystem.out.println("Orders: " + orders.size());',
    [('прямой порядок', 'List<Integer> orders = new ArrayList<>();\nfor (int x : data) orders.add(x);\nfor (int i = 0; i < orders.size(); i++) System.out.println("Order: " + orders.get(i));\nSystem.out.println("Orders: " + orders.size());'), ('повторы пропущены', 'List<Integer> orders = new ArrayList<>();\nfor (int x : data) if (!orders.contains(x)) orders.add(x);\nfor (int i = orders.size() - 1; i >= 0; i--) System.out.println("Order: " + orders.get(i));\nSystem.out.println("Orders: " + orders.size());')],
    'List',
    ('java/util/ArrayList', 'java/util/LinkedList'),
    'Список сохраняет повторяющиеся элементы и даёт доступ по индексу.'
))

TASKS.append(task(
    'java-att40-seeds',
    'Сорта семян',
    'В `data` записаны коды семян, встречающиеся при инвентаризации.',
    'Собери разные коды в TreeSet. Выведи по возрастанию по строке `Seed: ` и код, затем `Kinds: ` и число разных кодов.',
    '{9, 3, 9, 5}',
    ['{}', '{2, 2}', '{8, 1, 6}'],
    'Set<Integer> seeds = new TreeSet<>();\nfor (int x : data) seeds.add(x);\nfor (int x : seeds) System.out.println("Seed: " + x);\nSystem.out.println("Kinds: " + seeds.size());',
    [('нет устранения повторов', 'List<Integer> seeds = new ArrayList<>();\nfor (int x : data) seeds.add(x);\nfor (int x : seeds) System.out.println("Seed: " + x);\nSystem.out.println("Kinds: " + seeds.size());'), ('пропущен первый код', 'Set<Integer> seeds = new TreeSet<>();\nfor (int x : data) if (x != 9) seeds.add(x);\nfor (int x : seeds) System.out.println("Seed: " + x);\nSystem.out.println("Kinds: " + seeds.size());')],
    'TreeSet',
    ('java/util/TreeSet',),
    'TreeSet хранит разные значения в порядке возрастания.'
))

TASKS.append(task(
    'java-att40-museum',
    'Посетители выставки',
    'В `data` записаны коды посетителей по времени входа; повторный вход тоже записан.',
    'Сохрани разные коды в порядке первого появления в LinkedHashSet. Выведи их по одному как `Visitor: ` и код. Затем выведи `Repeat entries: ` и число повторных входов.',
    '{8, 3, 8, 2, 3}',
    ['{}', '{1}', '{5, 5, 5}', '{4, 2, 1}'],
    'Set<Integer> visitors = new LinkedHashSet<>();\nfor (int x : data) visitors.add(x);\nfor (int x : visitors) System.out.println("Visitor: " + x);\nSystem.out.println("Repeat entries: " + (data.length - visitors.size()));',
    [('сортировка вместо порядка входа', 'Set<Integer> visitors = new TreeSet<>();\nfor (int x : data) visitors.add(x);\nfor (int x : visitors) System.out.println("Visitor: " + x);\nSystem.out.println("Repeat entries: " + (data.length - visitors.size()));'), ('подсчёт всех входов', 'Set<Integer> visitors = new LinkedHashSet<>();\nfor (int x : data) visitors.add(x);\nfor (int x : visitors) System.out.println("Visitor: " + x);\nSystem.out.println("Repeat entries: " + (data.length));')],
    'LinkedHashSet',
    ('java/util/LinkedHashSet',),
    'LinkedHashSet убирает повторы и помнит порядок добавления.'
))

TASKS.append(task(
    'java-att40-station',
    'Частота маршрутов',
    'В `data` записаны номера маршрутов прибывших автобусов.',
    'С помощью Map подсчитай, сколько раз встретился каждый номер. Разрешены HashMap, LinkedHashMap или TreeMap. Затем снова перебери `data` по порядку и для каждого прибытия выведи `Route: `, номер, ` count: ` и итоговое число прибытий этого маршрута. Для пустого массива выведи `No arrivals`.',
    '{4, 2, 4, 4}',
    ['{}', '{1}', '{3, 3}', '{5, 2, 5, 2}'],
    'Map<Integer, Integer> counts = new HashMap<>();\nfor (int x : data) counts.put(x, counts.getOrDefault(x, 0) + 1);\nif (data.length == 0) System.out.println("No arrivals");\nfor (int x : data) System.out.println("Route: " + x + " count: " + counts.get(x));',
    [('не считает повторы', 'Map<Integer, Integer> counts = new HashMap<>();\nfor (int x : data) counts.put(x, 1);\nif (data.length == 0) System.out.println("No arrivals");\nfor (int x : data) System.out.println("Route: " + x + " count: " + counts.get(x));'), ('неверное начальное значение', 'Map<Integer, Integer> counts = new HashMap<>();\nfor (int x : data) counts.put(x, counts.getOrDefault(x, 1) + 1);\nif (data.length == 0) System.out.println("No arrivals");\nfor (int x : data) System.out.println("Route: " + x + " count: " + counts.get(x));')],
    'Map',
    ('java/util/HashMap', 'java/util/LinkedHashMap', 'java/util/TreeMap'),
    'В Map номер маршрута — ключ, а число прибытий — значение.'
))

TASKS.append(task(
    'java-att40-warehouse',
    'Остатки деталей',
    'В `data` записаны последовательные коды деталей, которые поступили на склад; каждый элемент означает одну деталь.',
    'С помощью TreeMap подсчитай число деталей каждого кода. Выведи коды по возрастанию: `Part: `, код, ` qty: ` и количество. После этого выведи `Types: ` и число разных кодов.',
    '{7, 2, 7, 4, 2}',
    ['{}', '{6}', '{5, 5, 5}', '{9, 1, 3}'],
    'Map<Integer, Integer> stock = new TreeMap<>();\nfor (int x : data) stock.put(x, stock.getOrDefault(x, 0) + 1);\nfor (int x : stock.keySet()) System.out.println("Part: " + x + " qty: " + stock.get(x));\nSystem.out.println("Types: " + stock.size());',
    [('считает только последнее поступление', 'Map<Integer, Integer> stock = new TreeMap<>();\nfor (int x : data) stock.put(x, 1);\nfor (int x : stock.keySet()) System.out.println("Part: " + x + " qty: " + stock.get(x));\nSystem.out.println("Types: " + stock.size());'), ('число деталей вместо числа видов', 'Map<Integer, Integer> stock = new TreeMap<>();\nfor (int x : data) stock.put(x, stock.getOrDefault(x, 0) + 1);\nfor (int x : stock.keySet()) System.out.println("Part: " + x + " qty: " + stock.get(x));\nSystem.out.println("Types: " + data.length);')],
    'TreeMap',
    ('java/util/TreeMap',),
    'TreeMap хранит пары по возрастанию ключей.'
))

TASKS.append(task(
    'java-att40-trail',
    'Маршрут прогулки',
    'В `data` перечислены номера остановок в порядке прохождения; одна остановка может встретиться несколько раз.',
    'Сохрани все остановки в ArrayList или LinkedList. Перебери список по порядку и выведи только остановки на чётных индексах (0, 2, 4 и так далее) как `Stop: ` и номер. В конце выведи `Selected: ` и число выведенных остановок.',
    '{6, 4, 6, 9, 2}',
    ['{}', '{7}', '{3, 3, 3, 3}', '{8, 1}'],
    'List<Integer> stops = new ArrayList<>();\nfor (int x : data) stops.add(x);\nint count = 0;\nfor (int i = 0; i < stops.size(); i++) {\n    if (i % 2 == 0) { System.out.println("Stop: " + stops.get(i)); count++; }\n}\nSystem.out.println("Selected: " + count);',
    [('нечётные индексы', 'List<Integer> stops = new ArrayList<>();\nfor (int x : data) stops.add(x);\nint count = 0;\nfor (int i = 0; i < stops.size(); i++) {\n    if (i % 2 == 1) { System.out.println("Stop: " + stops.get(i)); count++; }\n}\nSystem.out.println("Selected: " + count);'), ('пропущены повторения', 'List<Integer> stops = new ArrayList<>();\nfor (int x : data) if (!stops.contains(x)) stops.add(x);\nint count = 0;\nfor (int i = 0; i < stops.size(); i++) {\n    if (i % 2 == 0) { System.out.println("Stop: " + stops.get(i)); count++; }\n}\nSystem.out.println("Selected: " + count);')],
    'List',
    ('java/util/ArrayList', 'java/util/LinkedList'),
    'Список хранит порядок и повторения; индексы начинаются с нуля.'
))

# Проверяем, что ручное удаление повторов в списке не заменяет выбор множества.
TASKS[2].wrong.append(("правильный вывод через список вместо множества", """List<Integer> visitors = new ArrayList<>();
for (int x : data) if (!visitors.contains(x)) visitors.add(x);
for (int x : visitors) System.out.println("Visitor: " + x);
System.out.println("Repeat entries: " + (data.length - visitors.size()));"""))
# Квадратичный перебор может дать тот же вывод, но не выбирает Map.
TASKS[3].wrong.append(("правильный вывод без словаря", """if (data.length == 0) System.out.println("No arrivals");
for (int x : data) {
    int count = 0;
    for (int y : data) if (x == y) count++;
    System.out.println("Route: " + x + " count: " + count);
}"""))
