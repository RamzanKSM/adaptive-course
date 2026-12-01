"""Аттестация Java K32: переопределение методов, без тем после K32."""
from java_tasks import JavaOutputTask


def make(slug, title, parent, child, method, intro, parent_rule, child_rule,
         base, special, wrong_base, wrong_special, values, hidden, mode, expected):
    classes = f'''class {parent} {{
    int {method}(int value) {{ {base} }}
}}
class {child} extends {parent} {{
    @Override
    int {method}(int value) {{ {special} }}
}}'''
    prefix = f"{parent} regular = new {parent}();\n{child} special = new {child}();\n"
    actions = {
        "filter": (f'''int count = 0;
for (int value : values) {{
    int a = regular.{method}(value), b = special.{method}(value);
    if (b < a) {{ System.out.println("Cheaper: " + value); count++; }}
}}
System.out.println("Count: " + count);''', "Для каждого значения, где результат второго объекта строго меньше результата первого, выведи `Cheaper: ` и исходное число. После обхода выведи `Count: ` и число таких значений."),
        "count": (f'''int count = 0;
for (int value : values) {{
    int a = regular.{method}(value), b = special.{method}(value);
    if (a > b) count++;
}}
System.out.println("Regular more: " + count);
System.out.println("Other: " + (values.length - count));''', "Посчитай, сколько раз результат первого объекта строго больше результата второго. Выведи `Regular more: ` и это число, затем `Other: ` и число остальных случаев, включая равенство."),
        "max": (f'''int best = -1;
int index = -1;
for (int i = 0; i < values.length; i++) {{
    int diff = special.{method}(values[i]) - regular.{method}(values[i]);
    if (diff > best) {{ best = diff; index = i; }}
}}
if (index < 0) System.out.println("No batches");
else System.out.println("First best: " + index + ", extra: " + best);''', "Для каждой партии вычисли разность: результат второго объекта минус результат первого. Выведи `First best: `, индекс первой партии с наибольшей разностью, `, extra: ` и эту разность. Индексация с нуля. Если массив пуст, выведи `No batches`."),
        "sum": (f'''int a = 0, b = 0;
for (int value : values) {{ a += regular.{method}(value); b += special.{method}(value); }}
System.out.println("Regular: " + a);
System.out.println("Special: " + b);
if (a > b) System.out.println("Regular wins");
else if (b > a) System.out.println("Special wins");
else System.out.println("Tie");''', "Сложи отдельно результаты первого и второго объектов. Выведи суммы строками `Regular: ` и `Special: `. Затем выведи `Regular wins`, если первая сумма больше, `Special wins`, если больше вторая, или `Tie` при равенстве."),
        "threshold": (f'''int count = 0;
for (int value : values) {{
    int a = regular.{method}(value), b = special.{method}(value);
    if (a < 100 && b >= 100) {{ System.out.println("Extended: " + value); count++; }}
}}
System.out.println("Extended count: " + count);''', "Для каждого заряда, при котором обычный фонарь работает строго меньше 100 минут, а экономичный — не меньше 100, выведи `Extended: ` и исходный заряд. В конце выведи `Extended count: ` и число таких зарядов."),
        "changes": (f'''int extra = 0, capped = 0;
for (int value : values) {{
    int a = regular.{method}(value), b = special.{method}(value);
    extra += b - a;
    if (b == 14) capped++;
}}
System.out.println("Extra days: " + extra);
System.out.println("At limit: " + capped);''', "Сложи разницы между вторым и первым результатами и выведи `Extra days: ` и сумму. Затем выведи `At limit: ` и число случаев, где результат второго объекта равен 14."),
    }
    action, action_step = actions[mode]
    main = prefix + action
    checks = f'''Class<?> p = cls("{parent}");
Class<?> c = cls("{child}");
need(p != null && c != null, "Создай классы {parent} и {child} после Solution");
need(c.getSuperclass() == p, "Класс {child} должен наследовать {parent}");
try {{
    Method pm = p.getDeclaredMethod("{method}", int.class);
    Method cm = c.getDeclaredMethod("{method}", int.class);
    need(pm.getReturnType() == int.class && cm.getReturnType() == int.class &&
         !Modifier.isStatic(pm.getModifiers()) && !Modifier.isStatic(cm.getModifiers()) &&
         !Modifier.isPrivate(pm.getModifiers()) && !Modifier.isPrivate(cm.getModifiers()),
         "Оба метода {method} должны возвращать int и быть обычными доступными методами объекта");
    pm.setAccessible(true); cm.setAccessible(true);
    Object po = p.getDeclaredConstructor().newInstance();
    Object co = c.getDeclaredConstructor().newInstance();
    int[] inputs = {{0, 1, 7, 500}};
    int[] parentExpected = {{{", ".join(str(x) for x in expected[0])}}};
    int[] childExpected = {{{", ".join(str(x) for x in expected[1])}}};
    for (int i = 0; i < inputs.length; i++) {{
        need(((Integer) pm.invoke(po, inputs[i])) == parentExpected[i], "Проверь расчёт метода {method} в {parent}");
        need(((Integer) cm.invoke(co, inputs[i])) == childExpected[i], "Проверь переопределённый метод {method} в {child}");
    }}
}} catch (ReflectiveOperationException e) {{ need(false, "Опиши доступные классы и методы по условию"); }}'''
    return JavaOutputTask(
        skill="METHOD_OVERRIDE", difficulty=3, slug=slug, title=title,
        given=[("int[]", "values")], variants=[{"values": values}],
        hidden=[{"values": x} for x in hidden], intro=intro,
        steps=[
            f"После закрывающей скобки `Solution` создай класс `{parent}` без `public`. Опиши в нём обычный метод `int {method}(int value)`: {parent_rule}",
            f"Создай класс `{child}` — наследник `{parent}`. Переопредели в нём метод `int {method}(int value)` с пометкой `@Override`: {child_rule}",
            f"В `main` создай по одному объекту `{parent}` и `{child}`. Перебери массив `values` и получай результаты вызовами метода `{method}` у обоих объектов.",
            action_step,
        ],
        hint="В наследнике сигнатура метода должна совпадать с родительской. Для отдельных сумм заведи две переменные до цикла.",
        solution=main, classes=classes, constructs=["class", "for"], checks=checks,
        wrong=[("ошибка в расчёте обычного варианта", main, classes.replace(base, wrong_base)),
               ("ошибка в переопределённом расчёте", main, classes.replace(special, wrong_special))],
    )


TASKS = [
    make("java-att32-parking", "Парковка у вокзала", "Parking", "NightParking", "fee",
         "Для нескольких стоянок известна продолжительность в полных часах в массиве `values`. Сравни обычный и ночной тариф; все значения неотрицательны.",
         "верни 40 рублей за каждый час.", "верни 25 рублей за каждый час плюс 10 рублей за въезд, даже при нулевой длительности.",
         "return value * 40;", "return value * 25 + 10;", "return value * 25;", "return value * 25;",
         "{1, 3, 5}", ["{0}", "{2, 4}", "{}"], "filter", ([0, 40, 280, 20000], [10, 35, 185, 12510])),
    make("java-att32-greenhouse", "Полив теплицы", "Watering", "SeedlingWatering", "water",
         "В `values` записано число растений на каждой грядке. Нужно сравнить расход воды в миллилитрах для обычных растений и рассады; числа неотрицательны.",
         "верни по 300 мл на растение.", "верни по 120 мл на растение, но не меньше 500 мл на грядку, в том числе пустую.",
         "return value * 300;", "if (value * 120 < 500) return 500; return value * 120;", "return value * 120;", "return value * 120;",
         "{2, 5, 8}", ["{0, 1}", "{4, 6}", "{}"], "count", ([0, 300, 2100, 150000], [500, 500, 840, 60000])),
    make("java-att32-parcels", "Упаковка посылок", "Packing", "FragilePacking", "boxes",
         "Числа в `values` — количество предметов в каждой партии. В обычную коробку помещается 6 предметов, а для хрупких предметов — 4. Количество предметов неотрицательно.",
         "верни минимальное число коробок вместимостью 6; для нуля верни 0.", "верни минимальное число коробок вместимостью 4; для нуля верни 0.",
         "return (value + 5) / 6;", "return (value + 3) / 4;", "return value / 6;", "return value / 4;",
         "{6, 7, 9}", ["{0, 1}", "{4, 12, 24}", "{}"], "max", ([0, 1, 2, 84], [0, 1, 2, 125])),
    make("java-att32-museum", "Баллы музея", "Visit", "WeekendVisit", "points",
         "В `values` записаны суммы покупок посетителей в рублях. Музей начисляет целое число баллов по разным правилам в будни и выходные. Суммы неотрицательны.",
         "верни один балл за каждые полные 100 рублей.", "верни два балла за каждые полные 100 рублей; при сумме от 500 рублей включительно добавь ещё 3 балла.",
         "return value / 100;", "int result = value / 100 * 2; if (value >= 500) result += 3; return result;", "return value / 50;", "int result = value / 100 * 2; if (value > 500) result += 3; return result;",
         "{250, 500, 780}", ["{0, 99}", "{499, 501}", "{}"], "sum", ([0, 0, 0, 5], [0, 0, 0, 13])),
    make("java-att32-battery", "Заряд фонарей", "Lamp", "EcoLamp", "minutes",
         "Массив `values` содержит заряд разных аккумуляторов в условных единицах. Сравни время работы обычного и экономичного фонаря. Заряд неотрицателен.",
         "верни 3 минуты на единицу заряда.", "верни 5 минут на единицу заряда, но не больше 200 минут.",
         "return value * 3;", "if (value * 5 > 200) return 200; return value * 5;", "return value * 5;", "return value * 5;",
         "{10, 20, 33, 40, 55}", ["{0, 1}", "{19, 21, 34}", "{}"], "threshold", ([0, 3, 21, 1500], [0, 5, 35, 200])),
    make("java-att32-library", "Продление книг", "Loan", "MemberLoan", "days",
         "В `values` указано, сколько дней читатели просят добавить к сроку выдачи. Все числа неотрицательны. Сравни обычное продление и продление для участников клуба.",
         "верни запрошенное число дней, но не более 7.", "верни запрошенное число дней плюс 2 дня, но не более 14.",
         "if (value > 7) return 7; return value;", "if (value + 2 > 14) return 14; return value + 2;", "return value;", "return value + 2;",
         "{3, 7, 15}", ["{0, 12}", "{8, 13}", "{}"], "changes", ([0, 1, 7, 7], [2, 3, 9, 14])),
]
