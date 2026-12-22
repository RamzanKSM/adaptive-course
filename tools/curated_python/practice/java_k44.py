"""Тренировочный зачёт Java K44: задачи размера и вида зачёта — темы 1–44, с исключениями."""
from attestation.java_k44 import task
from java_oop_checks import exist, extends, private_field, declares, throws_decl, eq, fails, checks, need, own_checked, throws_own, fails_own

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
    'Посчитай стоимость входа для группы посетителей музея. Записи с невозможным возрастом не принимаются.\n\nМассивы одинаковой длины. В `ages[i]` записан возраст посетителя, `guided[i]` равно `true`, если он идёт с экскурсией. Кассир иногда ошибается в возрасте.',
    [
        'После `Solution` объяви класс `Visitor` без `public`. Конструктор `Visitor(int age)` сохраняет возраст в приватном поле, а метод `int getAge()` возвращает его.',
        'Если возраст меньше 0 или больше 120, конструктор бросает `IllegalArgumentException` с сообщением `Bad age: <возраст>`.',
        'Метод `int price()`: детям до 7 лет вход бесплатный, остальным — 400 рублей. Ребёнку 6 лет билет стоит 0, а 7-летнему — 400.',
        'Создай наследника `GuidedVisitor` с конструктором, который вызывает родительский. Переопредели `price()` с `@Override`: к результату `super.price()` прибавь 150 рублей за экскурсию.',
        'В `main` создавай посетителей нужного класса и добавляй их в `ArrayList<Visitor>`. Если конструктор бросил исключение, выведи его сообщение.',
        'После всех записей выведи `Visitors: <число принятых посетителей>` и `Total: <сумма их билетов>`.',
    ],
    "Исключение из конструктора не даёт объекту появиться, поэтому в список попадают только верные записи.",
    M1, C1,
    checks(exist("Visitor", "GuidedVisitor"), extends("GuidedVisitor", "Visitor"), private_field("Visitor"), declares("GuidedVisitor", "price"),
           fails("IllegalArgumentException", 'r.make("Visitor", I, -1)', "Для отрицательного возраста конструктор бросает IllegalArgumentException"),
           eq('r.call(r.make("Visitor", I, 6), "price", NO)', 0, "Детям до 7 лет вход бесплатный"),
           eq('r.call(r.make("GuidedVisitor", I, 30), "price", NO)', 550, "Проверь цену с экскурсией")),
    [("возраст не проверяется", M1, C1.replace('        if (age < 0 || age > 120) throw new IllegalArgumentException("Bad age: " + age);\n', "")),
     ("экскурсия без входного билета", M1, C1.replace("return super.price() + 150;", "return 150;"))],
))

# ───────── Банкомат: своё исключение с throws, finally, наследник с лимитом ─────────
C2 = '''class RefusedException extends Exception {
    RefusedException(String message) { super(message); }
}

class Atm {
    private int cash;

    Atm(int cash) { this.cash = cash; }

    int getCash() { return cash; }

    int limit() { return 5000; }

    void give(int amount) throws RefusedException {
        if (amount % 100 != 0) throw new RefusedException("Not a multiple of 100: " + amount);
        if (amount > limit()) throw new RefusedException("Over limit: " + amount);
        if (amount > cash) throw new RefusedException("No cash: " + amount);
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
    } catch (RefusedException e) {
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
    'Обработай запросы клиентов к банкомату по порядку и покажи, сколько денег в нём осталось.\n\nВ `cash` записан запас денег в банкомате, в `requests` — запрошенные суммы. `office` равно `true`, если банкомат стоит в офисе банка: там можно снять больше за один раз.',
    [
        'После `Solution` объяви класс `Atm` без `public`. Конструктор `Atm(int cash)` сохраняет запас денег в приватном поле, а метод `int getCash()` возвращает его.',
        'Добавь метод `int limit()`, который возвращает 5000 — наибольшую сумму за один раз.',
        'Объяви своё проверяемое исключение `RefusedException` — наследника `Exception` с конструктором `RefusedException(String message)`, который передаёт сообщение в `super(message)`.',
        'Метод `void give(int amount) throws RefusedException` проверяет запрос по порядку. Если сумма не кратна 100, брось `RefusedException` с сообщением `Not a multiple of 100: <сумма>`. Если она больше `limit()` — с сообщением `Over limit: <сумма>`. Если денег в банкомате меньше суммы — с сообщением `No cash: <сумма>`.',
        'Если все проверки пройдены, `give` уменьшает запас на сумму запроса.',
        'Создай наследника `OfficeAtm` и переопредели `limit()` с `@Override`, чтобы он возвращал 20000.',
        'В `main` создай банкомат нужного класса. Для каждого запроса выведи `Given: <сумма>`, а если поймал `RefusedException` — его сообщение. Все запросы, успешные и отклонённые, считай в блоке `finally`.',
        'Последней строкой выведи `Requests: <число запросов>, left: <остаток>`.',
    ],
    "`throws RefusedException` в заголовке обязывает поймать это исключение там, где метод вызывают.",
    M2, C2,
    checks(exist("Atm", "OfficeAtm"), extends("OfficeAtm", "Atm"), private_field("Atm"), declares("OfficeAtm", "limit"),
           own_checked("RefusedException"), throws_own("Atm", "give", "int.class", "RefusedException"),
           fails_own("RefusedException", 'r.call(r.make("Atm", I, 10000), "give", I, 6000)', "Обычный банкомат не выдаёт больше 5000 за раз"),
           eq('r.call(r.make("OfficeAtm", I, 0), "limit", NO)', 20000, "Лимит офисного банкомата — 20000")),
    [("лимит не проверяется", M2, C2.replace('        if (amount > limit()) throw new RefusedException("Over limit: " + amount);\n', "")),
     ("считаются только выдачи", M2.replace("    } finally {\n        tries++;\n    }", "    }").replace('System.out.println("Given: " + amount);', 'System.out.println("Given: " + amount);\n        tries++;'))],
))
