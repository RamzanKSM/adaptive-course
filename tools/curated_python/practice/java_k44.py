"""Тренировочный зачёт Java K44: задачи размера и вида зачёта — темы 1–44, с исключениями."""
from attestation.java_k44 import task
from java_oop_checks import exist, extends, private_field, declares, throws_decl, eq, fails, checks, need

TASKS = []

# ───────── Билеты в музей: исключение в конструкторе, наследник, ArrayList ─────────
C1 = '''class Visitor {
    private int age;

    Visitor(int age) {
        if (age < 0 || age > 120) throw new IllegalArgumentException("Bad age: " + age);
        this.age = age;
    }

    int getAge() { return age; }

    int price() {
        if (age < 7) return 0;
        return 400;
    }
}

class GuidedVisitor extends Visitor {
    GuidedVisitor(int age) { super(age); }

    @Override
    int price() { return super.price() + 150; }
}'''
M1 = '''List<Visitor> group = new ArrayList<>();
for (int i = 0; i < ages.length; i++) {
    try {
        if (guided[i]) group.add(new GuidedVisitor(ages[i]));
        else group.add(new Visitor(ages[i]));
    } catch (IllegalArgumentException e) {
        System.out.println(e.getMessage());
    }
}
int total = 0;
for (Visitor visitor : group) total += visitor.price();
System.out.println("Visitors: " + group.size());
System.out.println("Total: " + total);'''
TASKS.append(task(
    "java-practice44-museum", "Билеты в музей",
    [("int[]", "ages"), ("boolean[]", "guided")],
    {"ages": "{30, 5, -2, 12, 130}", "guided": "{true, true, false, false, true}"},
    [{"ages": "{}", "guided": "{}"}, {"ages": "{7, 6}", "guided": "{false, false}"}, {"ages": "{121, 0}", "guided": "{false, true}"}],
    "Касса музея записала посетителей: в `ages` возраст, в `guided[i]` — идёт ли посетитель с экскурсией. Массивы одинаковой длины; кассир иногда "
    "ошибается в возрасте.",
    ["После `Solution` создай класс `Visitor` без `public` с приватным полем возраста. Конструктор `Visitor(int age)` бросает "
     "`IllegalArgumentException` с сообщением `Bad age: ` и возраст, если возраст меньше 0 или больше 120. Метод `int price()`: детям до 7 лет "
     "вход бесплатный, остальным — 400 рублей.",
     "Создай наследника `GuidedVisitor` с конструктором, вызывающим родительский, и переопредели `price()` с `@Override`: плюс 150 рублей за экскурсию "
     "(через `super.price()`).",
     "В `main` создавай посетителей нужного класса в `ArrayList<Visitor>`; при исключении выведи его сообщение.",
     "Выведи `Visitors: ` и число принятых посетителей и `Total: ` и сумму их билетов."],
    "Исключение из конструктора не даёт объекту появиться, поэтому в список попадают только верные записи.",
    M1, C1,
    checks(exist("Visitor", "GuidedVisitor"), extends("GuidedVisitor", "Visitor"), private_field("Visitor"), declares("GuidedVisitor", "price"),
           fails("IllegalArgumentException", 'r.make("Visitor", I, -1)', "Для отрицательного возраста конструктор бросает IllegalArgumentException"),
           eq('r.call(r.make("Visitor", I, 6), "price", NO)', 0, "Детям до 7 лет вход бесплатный"),
           eq('r.call(r.make("GuidedVisitor", I, 30), "price", NO)', 550, "Проверь цену с экскурсией")),
    [("возраст не проверяется", M1, C1.replace('        if (age < 0 || age > 120) throw new IllegalArgumentException("Bad age: " + age);\n', "")),
     ("экскурсия без входного билета", M1, C1.replace("return super.price() + 150;", "return 150;"))],
))

# ───────── Банкомат: throws Exception, finally, наследник с лимитом ─────────
C2 = '''class Atm {
    private int cash;

    Atm(int cash) { this.cash = cash; }

    int getCash() { return cash; }

    int limit() { return 5000; }

    void give(int amount) throws Exception {
        if (amount % 100 != 0) throw new Exception("Not a multiple of 100: " + amount);
        if (amount > limit()) throw new Exception("Over limit: " + amount);
        if (amount > cash) throw new Exception("No cash: " + amount);
        cash -= amount;
    }
}

class OfficeAtm extends Atm {
    OfficeAtm(int cash) { super(cash); }

    @Override
    int limit() { return 20000; }
}'''
M2 = '''Atm atm;
if (office) atm = new OfficeAtm(cash);
else atm = new Atm(cash);
int tries = 0;
for (int amount : requests) {
    try {
        atm.give(amount);
        System.out.println("Given: " + amount);
    } catch (Exception e) {
        System.out.println(e.getMessage());
    } finally {
        tries++;
    }
}
System.out.println("Requests: " + tries + ", left: " + atm.getCash());'''
TASKS.append(task(
    "java-practice44-atm", "Банкомат",
    [("boolean", "office"), ("int", "cash"), ("int[]", "requests")],
    {"office": "false", "cash": "9000", "requests": "{3000, 250, 6000, 5000, 2000}"},
    [{"office": "true", "cash": "9000", "requests": "{3000, 250, 6000, 5000, 2000}"}, {"office": "false", "cash": "0", "requests": "{}"},
     {"office": "true", "cash": "30000", "requests": "{20000, 20100}"}],
    "Банкомат с запасом `cash` рублей обрабатывает запросы `requests` по порядку. `office` — стоит ли он в офисе банка (там лимит выше).",
    ["После `Solution` создай класс `Atm` без `public` с приватным полем запаса денег, конструктором `Atm(int cash)`, методами `int getCash()` и "
     "`int limit()`, который возвращает 5000 — наибольшую сумму за раз.",
     "Метод `void give(int amount) throws Exception` бросает `Exception` с сообщением `Not a multiple of 100: <сумма>`, если сумма не кратна 100, "
     "`Over limit: <сумма>`, если она больше `limit()`, и `No cash: <сумма>`, если денег не хватает (проверки в этом порядке); иначе выдаёт деньги.",
     "Создай наследника `OfficeAtm` и переопредели `limit()` с `@Override`: 20000.",
     "В `main` создай банкомат нужного класса. Для каждого запроса выведи `Given: <сумма>` или сообщение исключения; число запросов считай в `finally`.",
     "В конце выведи `Requests: <число>, left: <остаток>`."],
    "`throws Exception` в заголовке обязывает поймать исключение там, где метод вызывают.",
    M2, C2,
    checks(exist("Atm", "OfficeAtm"), extends("OfficeAtm", "Atm"), private_field("Atm"), declares("OfficeAtm", "limit"),
           need('Arrays.asList(r.find(cls("Atm"), "give", I).getExceptionTypes()).contains(Exception.class)', "Метод give должен объявлять throws Exception"),
           fails("Exception", 'r.call(r.make("Atm", I, 10000), "give", I, 6000)', "Обычный банкомат не выдаёт больше 5000 за раз"),
           eq('r.call(r.make("OfficeAtm", I, 0), "limit", NO)', 20000, "Лимит офисного банкомата — 20000")),
    [("лимит не проверяется", M2, C2.replace('        if (amount > limit()) throw new Exception("Over limit: " + amount);\n', "")),
     ("считаются только выдачи", M2.replace("    } finally {\n        tries++;\n    }", "    }").replace('System.out.println("Given: " + amount);', 'System.out.println("Given: " + amount);\n        tries++;'))],
))
