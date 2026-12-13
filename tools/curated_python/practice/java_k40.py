"""Тренировочная аттестация Java K40 (вариант 14 декабря): задачи размера и вида настоящей — темы 1–40, без исключений."""
from attestation.java_k40 import task
from java_oop_checks import exist, extends, implements, private_field, declares, eq, checks

TASKS = []

# ───────── Прокат лодок: наследник с super, LinkedHashMap часов по клиентам ─────────
C1 = '''class Boat {
    private int hours;

    Boat(int hours) { this.hours = hours; }

    int getHours() { return hours; }

    int price() { return hours * 300; }
}

class MotorBoat extends Boat {
    MotorBoat(int hours) { super(hours); }

    @Override
    int price() { return super.price() + getHours() * 200; }
}'''
M1 = '''Map<String, Integer> spent = new LinkedHashMap<>();
int motor = 0;
for (int i = 0; i < clients.length; i++) {
    Boat boat;
    if (motors[i]) {
        boat = new MotorBoat(hours[i]);
        motor++;
    } else boat = new Boat(hours[i]);
    spent.put(clients[i], spent.getOrDefault(clients[i], 0) + boat.price());
}
for (String client : spent.keySet()) System.out.println(client + ": " + spent.get(client));
System.out.println("Motor boats: " + motor);'''
TASKS.append(task(
    "java-practice40-boats", "Прокат лодок",
    [("String[]", "clients"), ("int[]", "hours"), ("boolean[]", "motors")],
    {"clients": '{"Ola", "Ivan", "Ola"}', "hours": "{2, 1, 3}", "motors": "{false, true, true}"},
    [{"clients": "{}", "hours": "{}", "motors": "{}"}, {"clients": '{"Zed", "Amy"}', "hours": "{1, 1}", "motors": "{false, false}"},
     {"clients": '{"Kim", "Kim"}', "hours": "{0, 4}", "motors": "{true, false}"}],
    "Лодочная станция записала прокаты: массивы одинаковой длины `clients` (имя), `hours` (часы) и `motors` (моторная ли лодка).",
    ["После `Solution` создай класс `Boat` без `public` с приватным полем часов, конструктором `Boat(int hours)`, методами `int getHours()` и "
     "`int price()`: 300 рублей в час.",
     "Создай наследника `MotorBoat` с конструктором, вызывающим родительский, и переопредели `price()` с `@Override`: обычная цена (через "
     "`super.price()`) плюс 200 рублей в час за топливо.",
     "В `main` создай для каждого проката лодку нужного класса в переменной типа `Boat` и копи траты клиентов в `LinkedHashMap<String, Integer>`; "
     "считай моторные лодки.",
     "Выведи клиентов в порядке первого проката строками `<имя>: <сумма>`, затем `Motor boats: ` и число моторных прокатов."],
    "LinkedHashMap помнит порядок, в котором ключи появились впервые.",
    M1, C1,
    checks(exist("Boat", "MotorBoat"), extends("MotorBoat", "Boat"), private_field("Boat"), declares("MotorBoat", "price"),
           eq('r.call(r.make("Boat", I, 2), "price", NO)', 600, "Проверь цену обычной лодки"),
           eq('r.call(r.make("MotorBoat", I, 3), "price", NO)', 1500, "Проверь цену моторной лодки")),
    [("моторная лодка без базовой цены", M1, C1.replace("return super.price() + getHours() * 200;", "return getHours() * 200;")),
     ("клиенты по алфавиту", M1.replace("new LinkedHashMap<>()", "new TreeMap<>()"))],
))

# ───────── Скидки в бассейне: интерфейс, TreeMap выручки по категориям ─────────
C2 = '''interface Discount {
    int apply(int sum);
}

class StudentDiscount implements Discount {
    public int apply(int sum) { return sum * 80 / 100; }
}

class SeniorDiscount implements Discount {
    public int apply(int sum) {
        int result = sum * 70 / 100;
        if (result < 100) return 100;
        return result;
    }
}

class NoDiscount implements Discount {
    public int apply(int sum) { return sum; }
}'''
M2 = '''Map<String, Integer> revenue = new TreeMap<>();
for (int i = 0; i < groups.length; i++) {
    Discount discount;
    if (groups[i].equals("student")) discount = new StudentDiscount();
    else if (groups[i].equals("senior")) discount = new SeniorDiscount();
    else discount = new NoDiscount();
    int pay = discount.apply(sums[i]);
    revenue.put(groups[i], revenue.getOrDefault(groups[i], 0) + pay);
}
int total = 0;
for (String group : revenue.keySet()) {
    System.out.println(group + ": " + revenue.get(group));
    total += revenue.get(group);
}
System.out.println("Total: " + total);'''
TASKS.append(task(
    "java-practice40-pool", "Скидки в бассейне",
    [("String[]", "groups"), ("int[]", "sums")],
    {"groups": '{"student", "adult", "senior", "student"}', "sums": "{500, 500, 100, 300}"},
    [{"groups": "{}", "sums": "{}"}, {"groups": '{"senior", "senior"}', "sums": "{1000, 140}"},
     {"groups": '{"adult", "child"}', "sums": "{250, 200}"}],
    "Касса бассейна записала покупки: в `groups` категория посетителя (`student`, `senior` или любая другая), в `sums` — сумма без скидки. "
    "Массивы одинаковой длины.",
    ["После `Solution` создай интерфейс `Discount` с методом `int apply(int sum)` — сумма к оплате.",
     "Классы, реализующие `Discount`: `StudentDiscount` — скидка 20% (`sum * 80 / 100`), `SeniorDiscount` — скидка 30% (`sum * 70 / 100`), "
     "но не меньше 100 рублей, `NoDiscount` — без скидки.",
     "В `main` для каждой покупки выбери скидку в переменной типа `Discount` и копи суммы к оплате по категориям в `TreeMap<String, Integer>`.",
     "Выведи категории по алфавиту строками `<категория>: <выручка>`, затем `Total: ` и общую выручку."],
    "Переменная типа интерфейса работает с любым классом, который его реализует.",
    M2, C2,
    checks(exist("Discount", "StudentDiscount", "SeniorDiscount", "NoDiscount"), implements("StudentDiscount", "Discount"),
           implements("SeniorDiscount", "Discount"), implements("NoDiscount", "Discount"),
           eq('r.call(r.make("StudentDiscount", NO), "apply", I, 500)', 400, "Студенческая скидка — 20%"),
           eq('r.call(r.make("SeniorDiscount", NO), "apply", I, 100)', 100, "Со скидкой для пенсионеров платят не меньше 100")),
    [("нет минимальной суммы", M2, C2.replace("        if (result < 100) return 100;\n", "")),
     ("категории в порядке покупок", M2.replace("new TreeMap<>()", "new LinkedHashMap<>()"))],
))
