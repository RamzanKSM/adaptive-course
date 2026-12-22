"""Зачёт Java K44: одна задача по всему курсу (темы 1–44, до throw/throws; в части сюжетов — своё проверяемое исключение).

Каждый сюжет требует своих классов с приватными полями и конструктором, наследования или интерфейса с
переопределением, коллекции, цикла с условиями и обработки исключений (try/catch, throw; в части сюжетов — finally,
throws). Структуры сюжетов различаются, чтобы соседи не подсказывали друг другу даже форму решения.
"""
import first_steps
from java_tasks import JavaOutputTask

from java_oop_checks import PRE, need, exist, extends, implements, private_field, static_int, declares, throws_decl, eq, fails, checks  # noqa: F401
from java_oop_checks import own_checked, throws_own, fails_own


def task(slug, title, given, data, hidden, intro, steps, hint, solution, classes, check, wrong, reset=""):
    return JavaOutputTask(
        skill="THROWS_BASIC", difficulty=3, slug=slug, title=title, given=given,
        variants=[data], hidden=hidden, intro=intro, steps=steps, hint=hint,
        solution=solution, classes=classes, constructs=["class", "for", "try"], checks=check, wrong=wrong, reset=reset,
        first_check=first_steps.JAVA.get(slug, ""),
    )


TASKS = []

# ───────── 1. Прокат велосипедов: наследник, исключение в конструкторе, ArrayList ─────────
C1 = '''class Rental {
    private int hours;

    Rental(int hours) {
        if (hours < 0) throw new IllegalArgumentException("Negative hours");
        this.hours = hours;
    }

    int getHours() { return hours; }

    int price() { return hours * 100; }
}

class ElectricRental extends Rental {
    ElectricRental(int hours) { super(hours); }

    @Override
    int price() { return getHours() * 150 + 50; }
}'''
M1 = '''List<Rental> rentals = new ArrayList<>();
for (int i = 0; i < types.length; i++) {
    try {
        if (types[i].equals("ebike")) rentals.add(new ElectricRental(hours[i]));
        else rentals.add(new Rental(hours[i]));
    } catch (IllegalArgumentException e) {
        System.out.println("Skipped: " + i);
    }
}
int total = 0;
for (Rental rental : rentals) {
    System.out.println(rental.getHours() + " h: " + rental.price());
    total += rental.price();
}
System.out.println("Total: " + total);
System.out.println("Rentals: " + rentals.size());'''
TASKS.append(task(
    "java-zach44-bike-rental", "Прокат велосипедов",
    [("String[]", "types"), ("int[]", "hours")],
    {"types": '{"bike", "ebike", "bike", "ebike"}', "hours": "{2, 1, -1, 3}"},
    [{"types": "{}", "hours": "{}"}, {"types": '{"ebike"}', "hours": "{-5}"},
     {"types": '{"bike", "ebike", "ebike"}', "hours": "{0, 0, 4}"}, {"types": '{"ebike", "bike"}', "hours": "{1, 10}"}],
    'Подготовь отчёт пункта проката за день: стоимость каждой аренды, общую выручку и число принятых заявок. Заявки с ошибкой в часах не принимаются.\n\nМассивы одинаковой длины. Для заявки с индексом `i` вид велосипеда записан в `types[i]`: `"ebike"` — электрический, любое другое значение — обычный. Число часов — в `hours[i]`. Иногда кассир вводит отрицательное число часов.',
    [
        'После `Solution` объяви класс `Rental` без `public`. Конструктор `Rental(int hours)` сохраняет часы в приватном поле `hours`, а метод `int getHours()` возвращает их.',
        'Если часов меньше нуля, конструктор `Rental` бросает `IllegalArgumentException`. Ноль часов — допустимая заявка.',
        'Добавь метод `int price()`: обычная аренда стоит 100 рублей за час. Например, 3 часа стоят 300 рублей.',
        'Создай наследника `ElectricRental` с конструктором `ElectricRental(int hours)`, который передаёт часы родительскому конструктору. Переопредели `price()` с `@Override`: 150 рублей за час плюс 50 рублей за зарядку. Например, 2 часа стоят 350 рублей, а 0 часов — 50.',
        'В `main` создай `List<Rental>`. Обработай заявки по порядку: создай объект нужного класса и добавь его в список. Создание оберни в `try`/`catch`. Если конструктор бросил исключение, выведи `Skipped: <индекс заявки>`, считая с нуля.',
        'После всех заявок выведи `<часы> h: <цена>` для каждой аренды из списка. Цену получай вызовом `price()` у элемента списка.',
        'Затем выведи `Total: <сумма цен>` и `Rentals: <число аренд в списке>`.',
    ],
    "Исключение из конструктора не даёт объекту появиться — в список попадают только верные заявки. Цену получай вызовом "
    "`price()` у элемента списка: метод выберется по настоящему классу объекта.",
    M1, C1,
    checks(exist("Rental", "ElectricRental"), extends("ElectricRental", "Rental"), private_field("Rental"),
           fails("IllegalArgumentException", "r.make(\"Rental\", I, -1)", "Конструктор Rental должен бросать IllegalArgumentException при отрицательных часах"),
           eq('r.call(r.make("Rental", I, 3), "price", NO)', 300, "Проверь метод price в Rental"),
           eq('r.call(r.make("ElectricRental", I, 2), "price", NO)', 350, "Проверь переопределённый метод price в ElectricRental"),
           declares("ElectricRental", "price")),
    [("нет проверки часов в конструкторе", M1, C1.replace('        if (hours < 0) throw new IllegalArgumentException("Negative hours");\n', "")),
     ("забыта плата за зарядку", M1, C1.replace("getHours() * 150 + 50", "getHours() * 150")),
     ("все заявки как обычные велосипеды", M1.replace('if (types[i].equals("ebike")) rentals.add(new ElectricRental(hours[i]));\n        else ', ""))],
))

# ───────── 2. Кинотеатр: интерфейс, throws Exception, TreeMap ─────────
C2 = '''interface Ticket {
    int price(int count);
}

class AdultTicket implements Ticket {
    public int price(int count) { return count * 350; }
}

class ChildTicket implements Ticket {
    public int price(int count) {
        if (count >= 3) return count * 200 - 100;
        return count * 200;
    }
}

class UnknownKindException extends Exception {
    UnknownKindException(String message) { super(message); }
}

class Cashier {
    static Ticket choose(String kind) throws UnknownKindException {
        if (kind.equals("adult")) return new AdultTicket();
        if (kind.equals("child")) return new ChildTicket();
        throw new UnknownKindException("Unknown kind: " + kind);
    }
}'''
M2 = '''Map<String, Integer> revenue = new TreeMap<>();
for (int i = 0; i < kinds.length; i++) {
    try {
        Ticket ticket = Cashier.choose(kinds[i]);
        revenue.put(kinds[i], revenue.getOrDefault(kinds[i], 0) + ticket.price(counts[i]));
    } catch (UnknownKindException e) {
        System.out.println(e.getMessage());
    }
}
int total = 0;
for (String kind : revenue.keySet()) {
    System.out.println(kind + ": " + revenue.get(kind));
    total += revenue.get(kind);
}
System.out.println("Total: " + total);'''
TASKS.append(task(
    "java-zach44-cinema", "Билеты в кино",
    [("String[]", "kinds"), ("int[]", "counts")],
    {"kinds": '{"adult", "child", "vip", "adult"}', "counts": "{2, 3, 1, 1}"},
    [{"kinds": "{}", "counts": "{}"}, {"kinds": '{"child", "child"}', "counts": "{2, 4}"},
     {"kinds": '{"student"}', "counts": "{5}"}, {"kinds": '{"child", "adult", "kid"}', "counts": "{1, 3, 2}"}],
    'Посчитай выручку кинотеатра по видам билетов и общую выручку за день.\n\nМассивы одинаковой длины. Покупка с индексом `i` — это `counts[i]` билетов вида `kinds[i]`, купленных за один раз. Количество всегда положительное. Иногда кассир вводит вид, которого нет: такая покупка не учитывается.',
    [
        'После `Solution` объяви интерфейс `Ticket` с методом `int price(int count)`. Он возвращает стоимость `count` билетов одной покупки.',
        'Реализуй `Ticket` в классе `AdultTicket`: каждый взрослый билет стоит 350 рублей.',
        'Реализуй `Ticket` в классе `ChildTicket`: детский билет стоит 200 рублей. Если за раз купили 3 детских билета или больше, вычти из суммы покупки 100 рублей. Например, 2 билета стоят 400 рублей, а 3 — 500.',
        'Объяви своё проверяемое исключение `UnknownKindException` — наследника `Exception`. Его конструктор `UnknownKindException(String message)` передаёт сообщение в `super(message)`.',
        'Создай класс `Cashier` со статическим методом `static Ticket choose(String kind) throws UnknownKindException`. Для `"adult"` верни `AdultTicket`, для `"child"` — `ChildTicket`. Для любого другого вида брось `UnknownKindException` с сообщением `Unknown kind: <вид>`.',
        'В `main` для каждой покупки получи билет через `Cashier.choose` и прибавь стоимость покупки к выручке её вида в `TreeMap<String, Integer>`. Поймай `UnknownKindException` и выведи его сообщение через `getMessage()`.',
        'После всех покупок выведи `<вид>: <выручка>` для каждого проданного вида в алфавитном порядке. Последней строкой выведи `Total: <общая выручка>`.',
    ],
    "`throws UnknownKindException` в заголовке метода обязывает вызывающий код поймать это исключение в `try`/`catch`. TreeMap сам хранит ключи по алфавиту.",
    M2, C2,
    checks(exist("Ticket", "AdultTicket", "ChildTicket", "Cashier"), implements("AdultTicket", "Ticket"), implements("ChildTicket", "Ticket"),
           own_checked("UnknownKindException"), throws_own("Cashier", "choose", "String.class", "UnknownKindException"),
           fails_own("UnknownKindException", 'r.stat("Cashier", "choose", S, "free")', "Для неизвестного вида choose должен бросать UnknownKindException"),
           eq('r.call(r.make("AdultTicket", NO), "price", I, 2)', 700, "Проверь стоимость взрослых билетов"),
           eq('r.call(r.make("ChildTicket", NO), "price", I, 2)', 400, "Проверь стоимость детских билетов"),
           eq('r.call(r.make("ChildTicket", NO), "price", I, 3)', 500, "Проверь скидку на детские билеты от трёх штук")),
    [("скидка только больше чем на 3 билета", M2, C2.replace("count >= 3", "count > 3")),
     ("выручка без сортировки по видам", M2.replace("new TreeMap<>()", "new LinkedHashMap<>()")),
     ("неизвестный вид считается взрослым", M2, C2.replace('throw new UnknownKindException("Unknown kind: " + kind);', 'return new AdultTicket();'))],
))

# ───────── 3. Банковский счёт: переопределение лимита, finally ─────────
C3 = '''class Account {
    private int balance;

    int getBalance() { return balance; }

    int limit() { return 0; }

    void deposit(int amount) { balance += amount; }

    void withdraw(int amount) {
        if (balance - amount < -limit()) throw new IllegalArgumentException("Not enough money");
        balance -= amount;
    }
}

class CreditAccount extends Account {
    @Override
    int limit() { return 500; }
}'''
M3 = '''Account account;
if (type.equals("credit")) account = new CreditAccount();
else account = new Account();
int done = 0;
for (int op : ops) {
    try {
        if (op >= 0) account.deposit(op);
        else account.withdraw(-op);
        System.out.println("Balance: " + account.getBalance());
    } catch (IllegalArgumentException e) {
        System.out.println("Declined: " + (-op));
    } finally {
        done++;
    }
}
System.out.println("Operations: " + done);'''
TASKS.append(task(
    "java-zach44-bank", "Банковский счёт",
    [("String", "type"), ("int[]", "ops")],
    {"type": '"credit"', "ops": "{500, -200, -600, 100, -900}"},
    [{"type": '"regular"', "ops": "{500, -200, -600, 100, -900}"}, {"type": '"credit"', "ops": "{}"},
     {"type": '"regular"', "ops": "{-1, 0}"}, {"type": '"credit"', "ops": "{-500, -1, 300}"}],
    'Проведи операции по счёту клиента и покажи баланс после каждой. Если снятие уводит баланс ниже допустимого, банк отказывает, и баланс не меняется.\n\nСчёт открывается с нулевым балансом. В `type` записан вид счёта: `"credit"` — кредитный, любое другое значение — обычный. В `ops` операции идут по порядку: положительное число или ноль — пополнение на эту сумму, отрицательное — снятие. Например, `-200` означает снять 200 рублей.',
    [
        'После `Solution` объяви класс `Account` без `public`. Баланс храни в приватном поле `balance`, в начале он равен 0. Метод `int getBalance()` возвращает баланс.',
        'Добавь метод `int limit()`, который возвращает 0 — на сколько рублей счёт может уйти в минус.',
        'Добавь `void deposit(int amount)`, который прибавляет сумму к балансу, и `void withdraw(int amount)`. Если после снятия баланс стал бы меньше `-limit()`, `withdraw` бросает `IllegalArgumentException` и баланс не меняет.',
        'Создай наследника `CreditAccount` и переопредели `limit()` с `@Override`, чтобы он возвращал 500. Кредитный счёт можно увести в минус до 500 рублей включительно: баланс -500 допустим, а -501 — уже нет.',
        'В `main` создай счёт нужного вида в переменной типа `Account`. После успешной операции выведи `Balance: <баланс>`. При отказе выведи `Declined: <сумма снятия>` положительным числом.',
        'Считай все обработанные операции, и успешные, и отклонённые: увеличивай счётчик в блоке `finally`. В конце выведи `Operations: <число>`.',
    ],
    "Метод `withdraw` написан один раз в `Account`, а предел он узнаёт вызовом `limit()` — у кредитного счёта сработает переопределённый вариант.",
    M3, C3,
    checks(exist("Account", "CreditAccount"), extends("CreditAccount", "Account"), private_field("Account"), declares("CreditAccount", "limit"),
           fails("IllegalArgumentException", 'r.call(r.make("Account", NO), "withdraw", I, 1)', "Обычный счёт не должен уходить в минус: withdraw бросает IllegalArgumentException"),
           eq('r.call(r.make("CreditAccount", NO), "limit", NO)', 500, "Метод limit в CreditAccount должен возвращать 500"),
           "{ Object c = r.make(\"CreditAccount\", NO); r.call(c, \"withdraw\", I, 500);\n"
           + need('(Integer) r.call(c, "getBalance", NO) == -500', "Кредитный счёт можно увести в минус до 500 рублей включительно")
           + fails("IllegalArgumentException", 'r.call(c, "withdraw", I, 1)', "Ниже минус 500 кредитный счёт не опускается") + "}\n"),
    [("кредитный предел без включительно", M3, C3.replace("balance - amount < -limit()", "balance - amount <= -limit()")),
     ("кредит без ограничения", M3, C3.replace("int limit() { return 500; }", "int limit() { return 1000000; }")),
     ("считаются только успешные операции", M3.replace("    } finally {\n        done++;\n    }", "    }").replace('System.out.println("Balance: " + account.getBalance());', 'System.out.println("Balance: " + account.getBalance());\n        done++;'))],
))

# ───────── 4. Курьерская доставка: super.cost, граница веса, LinkedHashMap ─────────
C4 = '''class Courier {
    int cost(int weight) {
        if (weight < 1 || weight > 30) throw new IllegalArgumentException("Bad weight");
        return 100 + weight * 20;
    }
}

class ExpressCourier extends Courier {
    @Override
    int cost(int weight) { return super.cost(weight) * 2; }
}'''
M4 = '''Courier courier;
if (service.equals("express")) courier = new ExpressCourier();
else courier = new Courier();
Map<String, Integer> totals = new LinkedHashMap<>();
for (int i = 0; i < clients.length; i++) {
    try {
        int price = courier.cost(weights[i]);
        totals.put(clients[i], totals.getOrDefault(clients[i], 0) + price);
    } catch (IllegalArgumentException e) {
        System.out.println("Rejected: " + clients[i] + " " + weights[i]);
    }
}
for (String client : totals.keySet()) System.out.println(client + ": " + totals.get(client));
System.out.println("Clients: " + totals.size());'''
TASKS.append(task(
    "java-zach44-courier", "Курьерская доставка",
    [("String", "service"), ("String[]", "clients"), ("int[]", "weights")],
    {"service": '"express"', "clients": '{"Ann", "Bob", "Ann", "Kim"}', "weights": "{3, 0, 12, 40}"},
    [{"service": '"standard"', "clients": '{"Zed", "Amy", "Zed"}', "weights": "{1, 30, 2}"},
     {"service": '"express"', "clients": "{}", "weights": "{}"},
     {"service": '"express"', "clients": '{"Max", "Lee"}', "weights": "{31, 30}"},
     {"service": '"standard"', "clients": '{"Ola"}', "weights": "{-2}"}],
    'Посчитай, сколько должен заплатить за доставку каждый отправитель. Посылки неподходящего веса служба не принимает.\n\nВ `service` указан тариф: `"express"` — срочный, любое другое значение — обычный. Тариф один для всех посылок. Массивы `clients` и `weights` одинаковой длины: посылку с индексом `i` отправляет `clients[i]`, её вес в килограммах — `weights[i]`. Один отправитель может прислать несколько посылок.',
    [
        'После `Solution` объяви класс `Courier` без `public` с методом `int cost(int weight)`. Обычная доставка стоит 100 рублей за посылку плюс 20 рублей за каждый килограмм. Например, посылка весом 5 кг стоит 200 рублей.',
        'Принимается вес от 1 до 30 кг включительно. Для другого веса `cost` бросает `IllegalArgumentException`.',
        'Создай наследника `ExpressCourier` и переопредели `cost` с `@Override`. Срочная доставка стоит вдвое дороже обычной: умножь на 2 результат `super.cost(weight)`. Так проверка веса сработает и для срочной доставки.',
        'В `main` выбери курьера по тарифу и сохрани его в переменной типа `Courier`. Для каждой посылки получи стоимость и прибавь её к сумме отправителя в `LinkedHashMap<String, Integer>`. Если посылку не приняли, выведи `Rejected: <имя> <вес>`.',
        'После всех посылок выведи `<имя>: <сумма>` для каждого отправителя в порядке его первой принятой посылки. Отправитель без принятых посылок в отчёт не попадает. Последней строкой выведи `Clients: <число отправителей в отчёте>`.',
    ],
    "`super.cost(weight)` вызывает родительский метод вместе с его проверкой — исключение пролетит и из наследника.",
    M4, C4,
    checks(exist("Courier", "ExpressCourier"), extends("ExpressCourier", "Courier"), declares("ExpressCourier", "cost"),
           eq('r.call(r.make("Courier", NO), "cost", I, 5)', 200, "Проверь расчёт обычной доставки"),
           eq('r.call(r.make("ExpressCourier", NO), "cost", I, 5)', 400, "Срочная доставка стоит вдвое дороже обычной"),
           fails("IllegalArgumentException", 'r.call(r.make("Courier", NO), "cost", I, 0)', "Для веса меньше 1 кг cost должен бросать IllegalArgumentException"),
           fails("IllegalArgumentException", 'r.call(r.make("ExpressCourier", NO), "cost", I, 31)', "Срочная доставка тоже не принимает вес больше 30 кг")),
    [("вес 30 кг не принимается", M4, C4.replace("weight > 30", "weight >= 30")),
     ("отправители по алфавиту", M4.replace("new LinkedHashMap<>()", "new TreeMap<>()")),
     ("удваивается только плата за вес", M4, C4.replace("return super.cost(weight) * 2;", "super.cost(weight); return 100 + weight * 40;"))],
))

# ───────── 5. Фитнес-клуб: static-счётчик, исключение в конструкторе, HashSet ─────────
C5 = '''class Member {
    static int created = 0;
    private String name;
    private int visits;

    Member(String name, int visits) {
        if (name.isEmpty()) throw new IllegalArgumentException("Empty name");
        this.name = name;
        this.visits = visits;
        created++;
    }

    String getName() { return name; }

    int getVisits() { return visits; }

    int fee() {
        if (visits > 8) return 1500 + (visits - 8) * 200;
        return 1500;
    }
}

class VipMember extends Member {
    VipMember(String name, int visits) { super(name, visits); }

    @Override
    int fee() { return 3000; }
}'''
M5 = '''Set<String> seen = new HashSet<>();
for (int i = 0; i < names.length; i++) {
    if (seen.contains(names[i])) {
        System.out.println("Duplicate: " + names[i]);
        continue;
    }
    try {
        Member member;
        if (plans[i].equals("vip")) member = new VipMember(names[i], visits[i]);
        else member = new Member(names[i], visits[i]);
        seen.add(member.getName());
        System.out.println(member.getName() + " " + member.fee());
    } catch (IllegalArgumentException e) {
        System.out.println("Invalid at " + i);
    }
}
System.out.println("Created: " + Member.created);'''
TASKS.append(task(
    "java-zach44-fitness", "Абонементы фитнес-клуба",
    [("String[]", "names"), ("String[]", "plans"), ("int[]", "visits")],
    {"names": '{"Leo", "", "Mia", "Leo"}', "plans": '{"basic", "vip", "vip", "basic"}', "visits": "{12, 5, 3, 4}"},
    [{"names": "{}", "plans": "{}", "visits": "{}"},
     {"names": '{"Sam", "Ada", "Sam"}', "plans": '{"vip", "basic", "vip"}', "visits": "{20, 8, 1}"},
     {"names": '{"", ""}', "plans": '{"basic", "basic"}', "visits": "{1, 2}"},
     {"names": '{"Kai"}', "plans": '{"basic"}', "visits": "{9}"}],
    'Оформи месячные абонементы фитнес-клуба и выведи стоимость каждого. Одному человеку оформляют только один абонемент.\n\nМассивы одинаковой длины. Для заявки с индексом `i` имя клиента записано в `names[i]`, тариф — в `plans[i]` (`"vip"` или любое другое значение — обычный), число посещений — в `visits[i]`. Иногда имя забывают ввести, тогда в `names[i]` пустая строка.',
    [
        'После `Solution` объяви класс `Member` без `public`. Конструктор `Member(String name, int visits)` сохраняет имя и число посещений в приватных полях, а метод `String getName()` возвращает имя.',
        'Добавь общее для всех абонементов поле `static int created`. Если имя пустое, конструктор бросает `IllegalArgumentException`. Для верных данных он увеличивает `created` на один.',
        'Метод `int fee()` в `Member` возвращает 1500 рублей и добавляет 200 рублей за каждое посещение сверх восьми. Например, 8 посещений стоят 1500, а 10 — 1900.',
        'Создай наследника `VipMember` с конструктором `VipMember(String name, int visits)`, который вызывает родительский. Переопредели `fee()` с `@Override`: VIP-абонемент стоит 3000 рублей при любом числе посещений.',
        'В `main` храни имена оформленных клиентов в `HashSet<String>`. Если имя заявки уже есть во множестве, выведи `Duplicate: <имя>` и ничего не создавай. Иначе создай абонемент нужного класса, добавь имя во множество и выведи `<имя> <стоимость>`. Если конструктор бросил исключение, выведи `Invalid at <индекс заявки>`.',
        'Последней строкой выведи `Created: <значение Member.created>`.',
    ],
    "Статическое поле одно на весь класс — его увеличивает каждый успешно созданный объект, в том числе VipMember через `super(...)`.",
    M5, C5,
    checks(exist("Member", "VipMember"), extends("VipMember", "Member"), private_field("Member"), static_int("Member", "created"),
           declares("VipMember", "fee"),
           fails("IllegalArgumentException", 'r.make("Member", SI, "", 1)', "Конструктор Member должен бросать IllegalArgumentException для пустого имени"),
           eq('r.call(r.make("Member", SI, "A", 10), "fee", NO)', 1900, "Проверь стоимость обычного абонемента"),
           eq('r.call(r.make("Member", SI, "A", 8), "fee", NO)', 1500, "Доплата начинается только после восьмого посещения"),
           eq('r.call(r.make("VipMember", SI, "B", 20), "fee", NO)', 3000, "VIP-абонемент стоит 3000")),
    [("счётчик растёт до проверки имени", M5, C5.replace('    Member(String name, int visits) {\n        if', '    Member(String name, int visits) {\n        created++;\n        if').replace("        this.visits = visits;\n        created++;\n", "        this.visits = visits;\n")),
     ("повторные имена не отсекаются", M5.replace('    if (seen.contains(names[i])) {\n        System.out.println("Duplicate: " + names[i]);\n        continue;\n    }\n', "")),
     ("доплата с восьмого посещения", M5, C5.replace("if (visits > 8) return 1500 + (visits - 8) * 200;", "if (visits >= 8) return 1500 + (visits - 7) * 200;"))],
    reset='setStatic("Member", "created", 0);',
))

# ───────── 6. Гостиница: интерфейс, static-метод с throws, finally ─────────
C6 = '''interface Room {
    int nightPrice();
}

class StandardRoom implements Room {
    private int guests;

    StandardRoom(int guests) { this.guests = guests; }

    public int nightPrice() { return 2500 + (guests - 1) * 500; }
}

class SuiteRoom implements Room {
    public int nightPrice() { return 6000; }
}

class BadNightsException extends Exception {
    BadNightsException(String message) { super(message); }
}

class Reception {
    static int bill(Room room, int nights) throws BadNightsException {
        if (nights <= 0) throw new BadNightsException("Bad nights");
        return room.nightPrice() * nights;
    }
}'''
M6 = '''List<Integer> bills = new ArrayList<>();
int checked = 0;
for (int i = 0; i < rooms.length; i++) {
    Room room;
    if (rooms[i].equals("suite")) room = new SuiteRoom();
    else room = new StandardRoom(guests[i]);
    try {
        int sum = Reception.bill(room, nights[i]);
        bills.add(sum);
        System.out.println("Booking " + i + ": " + sum);
    } catch (BadNightsException e) {
        System.out.println("Booking " + i + ": " + e.getMessage());
    } finally {
        checked++;
    }
}
System.out.println("Checked: " + checked);
if (bills.isEmpty()) System.out.println("No bills");
else {
    int max = bills.get(0);
    for (int sum : bills) if (sum > max) max = sum;
    System.out.println("Max: " + max);
}'''
TASKS.append(task(
    "java-zach44-hotel", "Бронирования гостиницы",
    [("String[]", "rooms"), ("int[]", "guests"), ("int[]", "nights")],
    {"rooms": '{"standard", "suite", "standard"}', "guests": "{2, 1, 3}", "nights": "{3, 0, 2}"},
    [{"rooms": "{}", "guests": "{}", "nights": "{}"},
     {"rooms": '{"suite", "standard"}', "guests": "{4, 1}", "nights": "{1, 5}"},
     {"rooms": '{"standard"}', "guests": "{2}", "nights": "{-1}"},
     {"rooms": '{"standard", "suite", "standard"}', "guests": "{4, 2, 1}", "nights": "{2, 1, 1}"}],
    'Проверь бронирования гостиницы и посчитай стоимость каждого. В конце покажи, сколько броней проверено, и самую дорогую верную бронь.\n\nМассивы одинаковой длины. Для брони с индексом `i` тип номера записан в `rooms[i]`: `"suite"` — люкс, любое другое значение — стандартный. Число гостей — в `guests[i]`, оно не меньше одного. Число ночей — в `nights[i]`. Ошибочная бронь содержит ноль или отрицательное число ночей.',
    [
        'После `Solution` объяви интерфейс `Room` с методом `int nightPrice()` — стоимость одной ночи.',
        'Класс `StandardRoom` реализует `Room`. Конструктор `StandardRoom(int guests)` сохраняет число гостей в приватном поле. Ночь стоит 2500 рублей за первого гостя и ещё 500 за каждого следующего. Например, для 3 гостей ночь стоит 3500.',
        'Класс `SuiteRoom` реализует `Room`: ночь в люксе стоит 6000 рублей при любом числе гостей.',
        'Объяви своё проверяемое исключение `BadNightsException` — наследника `Exception` с конструктором `BadNightsException(String message)`, который передаёт сообщение в `super(message)`.',
        'Создай класс `Reception` со статическим методом `static int bill(Room room, int nights) throws BadNightsException`. Если ночей меньше одной, брось `BadNightsException` с сообщением `Bad nights`. Иначе верни цену ночи, умноженную на число ночей.',
        'В `main` для каждой брони создай номер нужного класса и вызови `Reception.bill`. Выведи `Booking <индекс>: <сумма>` и сохрани сумму в `ArrayList<Integer>`. Если поймал `BadNightsException`, выведи `Booking <индекс>: <сообщение исключения>`. Индексы считай с нуля.',
        'Число проверенных броней, верных и ошибочных, увеличивай в блоке `finally`. После всех броней выведи `Checked: <число>`. Последней строкой выведи `Max: <наибольшая сумма>`, а если верных броней не было — `No bills`.',
    ],
    "Метод `bill` работает с любым номером через интерфейс `Room` и не знает, люкс это или стандартный номер.",
    M6, C6,
    checks(exist("Room", "StandardRoom", "SuiteRoom", "Reception"), implements("StandardRoom", "Room"), implements("SuiteRoom", "Room"),
           private_field("StandardRoom"), own_checked("BadNightsException"), throws_own("Reception", "bill", 'cls("Room"), int.class', "BadNightsException"),
           eq('r.call(r.make("StandardRoom", I, 1), "nightPrice", NO)', 2500, "Проверь цену стандартного номера на одного гостя"),
           eq('r.call(r.make("StandardRoom", I, 4), "nightPrice", NO)', 4000, "Проверь доплату за гостей в стандартном номере"),
           eq('r.call(r.make("SuiteRoom", NO), "nightPrice", NO)', 6000, "Люкс стоит 6000 за ночь"),
           fails_own("BadNightsException", 'r.stat("Reception", "bill", new Class<?>[]{cls("Room"), int.class}, r.make("SuiteRoom", NO), 0)', "При нуле ночей bill должен бросать BadNightsException")),
    [("доплата за всех гостей", M6, C6.replace("(guests - 1) * 500", "guests * 500")),
     ("ноль ночей считается верным", M6, C6.replace("nights <= 0", "nights < 0")),
     ("проверенными считаются только верные брони", M6.replace("    } finally {\n        checked++;\n    }", "    }").replace("bills.add(sum);", "bills.add(sum);\n        checked++;"))],
))

# ───────── 7. Склад магазина: TreeMap объектов, HashSet, сообщение исключения ─────────
C7 = '''class Product {
    private String name;
    private int qty;

    Product(String name) { this.name = name; }

    String getName() { return name; }

    int getQty() { return qty; }

    void change(int delta) {
        if (qty + delta < 0) throw new IllegalArgumentException("Not enough " + name);
        qty += delta;
    }

    String label() { return name; }
}

class FreshProduct extends Product {
    FreshProduct(String name) { super(name); }

    @Override
    String label() { return getName() + " (fresh)"; }
}'''
M7 = '''Set<String> freshNames = new HashSet<>();
for (String name : fresh) freshNames.add(name);
Map<String, Product> stock = new TreeMap<>();
for (int i = 0; i < names.length; i++) {
    if (!stock.containsKey(names[i])) {
        if (freshNames.contains(names[i])) stock.put(names[i], new FreshProduct(names[i]));
        else stock.put(names[i], new Product(names[i]));
    }
    try {
        stock.get(names[i]).change(deltas[i]);
    } catch (IllegalArgumentException e) {
        System.out.println("Error: " + e.getMessage());
    }
}
for (Product product : stock.values()) System.out.println(product.label() + ": " + product.getQty());'''
TASKS.append(task(
    "java-zach44-store", "Склад магазина",
    [("String[]", "fresh"), ("String[]", "names"), ("int[]", "deltas")],
    {"fresh": '{"milk", "bread"}', "names": '{"milk", "bread", "milk", "salt", "bread"}', "deltas": "{10, 5, -4, 3, -8}"},
    [{"fresh": "{}", "names": "{}", "deltas": "{}"},
     {"fresh": '{"fish"}', "names": '{"fish", "rice", "fish"}', "deltas": "{-1, 2, 0}"},
     {"fresh": '{"egg"}', "names": '{"tea", "egg", "egg", "egg"}', "deltas": "{1, 6, -6, -1}"},
     {"fresh": '{"cake", "jam"}', "names": '{"jam", "cake"}', "deltas": "{2, 3}"}],
    'Проведи операции склада по порядку и покажи остаток каждого товара. Продать больше, чем есть на складе, нельзя.\n\nВ `fresh` перечислены скоропортящиеся товары. Массивы `names` и `deltas` одинаковой длины и описывают операции: в `names[i]` название товара, в `deltas[i]` изменение количества. Поступление положительное, продажа отрицательная. Сначала на складе нет ни одного товара.',
    [
        'После `Solution` объяви класс `Product` без `public`. Конструктор `Product(String name)` сохраняет название в приватном поле. Количество тоже хранится в приватном поле и сначала равно 0. Добавь методы `String getName()` и `int getQty()`.',
        'Метод `void change(int delta)` прибавляет `delta` к количеству. Если количество стало бы отрицательным, метод бросает `IllegalArgumentException` с сообщением `Not enough <название>` и количество не меняет.',
        'Метод `String label()` в `Product` возвращает название. Создай наследника `FreshProduct` и переопредели `label()` с `@Override`: он возвращает название и ` (fresh)`, например `milk (fresh)`.',
        'В `main` собери названия скоропортящихся товаров в `HashSet<String>`. Товары храни в `TreeMap<String, Product>` по названию. Когда товар встречается впервые, создай объект нужного класса. Товар остаётся в учёте, даже если его первая операция не удалась.',
        'Для каждой операции вызови `change`. Если метод бросил исключение, выведи `Error: <сообщение исключения>`.',
        'После всех операций выведи `<label()>: <количество>` для каждого товара по алфавиту названий.',
    ],
    "Сообщение исключения задаётся при `throw new IllegalArgumentException(\"...\")` и читается через `e.getMessage()`.",
    M7, C7,
    checks(exist("Product", "FreshProduct"), extends("FreshProduct", "Product"), private_field("Product"), declares("FreshProduct", "label"),
           "{ Object p = r.make(\"Product\", S, \"tea\"); r.call(p, \"change\", I, 4);\n"
           + eq('r.call(p, "getQty", NO)', 4, "Метод change должен менять количество товара")
           + fails("IllegalArgumentException", 'r.call(p, "change", I, -5)', "Если товара не хватает, change должен бросать IllegalArgumentException")
           + eq('r.call(p, "getQty", NO)', 4, "При нехватке товара количество не меняется") + "}\n",
           eq('r.call(r.make("FreshProduct", S, "egg"), "label", NO)', '"egg (fresh)"', "Проверь label у FreshProduct")),
    [("продажа уводит в минус", M7, C7.replace('        if (qty + delta < 0) throw new IllegalArgumentException("Not enough " + name);\n', "")),
     ("label не переопределён", M7, C7.replace('''    @Override
    String label() { return getName() + " (fresh)"; }''', "")),
     ("сообщение без названия товара", M7, C7.replace('"Not enough " + name', '"Not enough"'))],
))

# ───────── 8. Турнир: проверка в методе, переопределённый бонус, ArrayList игроков ─────────
C8 = '''class Player {
    private String name;
    private int score;

    Player(String name) { this.name = name; }

    String getName() { return name; }

    int getScore() { return score; }

    int bonus(int points) { return points; }

    void addRound(int points) {
        if (points < 0 || points > 10) throw new IllegalArgumentException("Bad points");
        score += bonus(points);
    }
}

class ProPlayer extends Player {
    ProPlayer(String name) { super(name); }

    @Override
    int bonus(int points) {
        if (points == 10) return 20;
        return points;
    }
}'''
M8 = '''List<Player> players = new ArrayList<>();
for (String name : names) {
    if (name.equals(pro)) players.add(new ProPlayer(name));
    else players.add(new Player(name));
}
for (int j = 0; j < rounds.length; j++) {
    Player player = players.get(j % players.size());
    try {
        player.addRound(rounds[j]);
    } catch (IllegalArgumentException e) {
        System.out.println("Invalid: " + player.getName() + " " + rounds[j]);
    }
}
Player best = players.get(0);
for (Player player : players) {
    System.out.println(player.getName() + ": " + player.getScore());
    if (player.getScore() > best.getScore()) best = player;
}
System.out.println("Winner: " + best.getName());'''
TASKS.append(task(
    "java-zach44-tournament", "Турнир по дартсу",
    [("String[]", "names"), ("String", "pro"), ("int[]", "rounds")],
    {"names": '{"Zoe", "Max"}', "pro": '"Max"', "rounds": "{7, 10, 12, 10, 5, -1}"},
    [{"names": '{"Ann", "Bob", "Cid"}', "pro": '"Bob"', "rounds": "{}"},
     {"names": '{"Ann", "Bob"}', "pro": '"Ann"', "rounds": "{10, 10, 5, 11}"},
     {"names": '{"Tim"}', "pro": '"Nobody"', "rounds": "{10, 0, 3}"},
     {"names": '{"Ivy", "Joe"}', "pro": '"Joe"', "rounds": "{8, 4, 0, 4}"}],
    'Подведи итоги турнира по дартсу: посчитай очки каждого игрока и определи победителя.\n\nИгроки из `names` бросают по очереди, в массиве хотя бы одно имя. Раунд `rounds[j]` принадлежит игроку с индексом `j % names.length`. Например, при двух игроках раунды 0, 2, 4 бросает первый, а 1, 3, 5 — второй. В `pro` записано имя профессионала, оно может не совпасть ни с одним игроком. Судья иногда записывает ошибочные очки.',
    [
        'После `Solution` объяви класс `Player` без `public`. Конструктор `Player(String name)` сохраняет имя в приватном поле. Сумма очков тоже хранится в приватном поле и сначала равна 0. Добавь методы `String getName()` и `int getScore()`.',
        'Метод `int bonus(int points)` возвращает очки раунда без изменений. Метод `void addRound(int points)` бросает `IllegalArgumentException`, если очков меньше 0 или больше 10. Иначе он прибавляет к сумме результат `bonus(points)`.',
        'Создай наследника `ProPlayer` и переопредели `bonus` с `@Override`. За идеальный раунд в 10 очков профессионал получает 20, за остальные — столько, сколько выбил.',
        'В `main` создай `List<Player>` в порядке `names`: для имени из `pro` — `ProPlayer`, для остальных — `Player`. Раздай раунды по очереди. Если `addRound` бросил исключение, выведи `Invalid: <имя> <очки>`. Ошибочный раунд всё равно считается ходом этого игрока.',
        'Выведи `<имя>: <сумма>` для каждого игрока в исходном порядке. Затем выведи `Winner: <имя игрока с наибольшей суммой>`. При равенстве побеждает тот, кто стоит в `names` раньше.',
    ],
    "`addRound` написан только в `Player`, но вызывает `bonus` — у профессионала сработает его вариант.",
    M8, C8,
    checks(exist("Player", "ProPlayer"), extends("ProPlayer", "Player"), private_field("Player"), declares("ProPlayer", "bonus"),
           fails("IllegalArgumentException", 'r.call(r.make("Player", S, "A"), "addRound", I, 11)', "addRound должен бросать IllegalArgumentException для очков больше 10"),
           eq('r.call(r.make("ProPlayer", S, "A"), "bonus", I, 10)', 20, "Профессионал получает 20 за 10 очков"),
           eq('r.call(r.make("ProPlayer", S, "A"), "bonus", I, 9)', 9, "За неидеальный раунд профессионал получает очки как есть"),
           eq('r.call(r.make("Player", S, "A"), "bonus", I, 10)', 10, "Обычный игрок получает очки раунда как есть")),
    [("профессионал удваивает любой раунд", M8, C8.replace("        if (points == 10) return 20;\n        return points;", "        return points * 2;")),
     ("10 очков считаются ошибкой", M8, C8.replace("points > 10", "points >= 10")),
     ("при равенстве побеждает последний", M8.replace("player.getScore() > best.getScore()", "player.getScore() >= best.getScore()"))],
))

# ───────── 9. Кофейня: интерфейс, фабрика с IllegalArgumentException, TreeMap счётчиков ─────────
C9 = '''interface Drink {
    int price();
}

class Coffee implements Drink {
    private int size;

    Coffee(int size) {
        if (size < 1 || size > 3) throw new IllegalArgumentException("Bad size: " + size);
        this.size = size;
    }

    public int price() { return 120 + (size - 1) * 40; }
}

class Tea implements Drink {
    public int price() { return 90; }
}

class Barista {
    static Drink make(String kind, int size) {
        if (kind.equals("coffee")) return new Coffee(size);
        if (kind.equals("tea")) return new Tea();
        throw new IllegalArgumentException("Unknown drink: " + kind);
    }
}'''
M9 = '''Map<String, Integer> counts = new TreeMap<>();
int revenue = 0;
for (int i = 0; i < orders.length; i++) {
    try {
        Drink drink = Barista.make(orders[i], sizes[i]);
        revenue += drink.price();
        counts.put(orders[i], counts.getOrDefault(orders[i], 0) + 1);
    } catch (IllegalArgumentException e) {
        System.out.println(e.getMessage());
    }
}
for (String kind : counts.keySet()) System.out.println(kind + ": " + counts.get(kind));
System.out.println("Revenue: " + revenue);'''
TASKS.append(task(
    "java-zach44-coffee", "Заказы кофейни",
    [("String[]", "orders"), ("int[]", "sizes")],
    {"orders": '{"coffee", "tea", "coffee", "cocoa"}', "sizes": "{2, 1, 4, 1}"},
    [{"orders": "{}", "sizes": "{}"}, {"orders": '{"tea", "tea", "coffee"}', "sizes": "{3, 0, 3}"},
     {"orders": '{"coffee", "coffee"}', "sizes": "{0, 1}"}, {"orders": '{"juice", "coffee"}', "sizes": "{2, 2}"}],
    'Обработай заказы кофейни: посчитай, сколько продано каждого напитка и сколько денег получено.\n\nМассивы одинаковой длины. В `orders[i]` записан напиток, в `sizes[i]` — размер стакана. Кофе бывает размеров 1, 2 и 3. Размер чая не важен, чай принимается с любым размером. В заказах встречаются ошибки: неизвестный напиток или неверный размер кофе.',
    [
        'После `Solution` объяви интерфейс `Drink` с методом `int price()`.',
        'Класс `Coffee` реализует `Drink` и хранит размер в приватном поле. Конструктор `Coffee(int size)` бросает `IllegalArgumentException` с сообщением `Bad size: <размер>`, если размер не от 1 до 3. Кофе стоит 120 рублей и ещё 40 за каждую ступень после первой: размер 1 — 120, 2 — 160, 3 — 200.',
        'Класс `Tea` реализует `Drink` и стоит 90 рублей.',
        'Создай класс `Barista` со статическим методом `static Drink make(String kind, int size)`. Для `"coffee"` верни новый `Coffee(size)`, для `"tea"` — новый `Tea`. Для другого названия брось `IllegalArgumentException` с сообщением `Unknown drink: <название>`.',
        'В `main` получи напиток для каждого заказа через `Barista.make`. Для верного заказа прибавь цену к выручке и увеличь счётчик напитка в `TreeMap<String, Integer>` на один. Для ошибочного заказа выведи сообщение исключения.',
        'После всех заказов выведи `<напиток>: <число>` для каждого проданного напитка по алфавиту. Последней строкой выведи `Revenue: <выручка>`.',
    ],
    "Исключение из конструктора `Coffee` пролетает через `Barista.make` и ловится в `main` тем же `catch`.",
    M9, C9,
    checks(exist("Drink", "Coffee", "Tea", "Barista"), implements("Coffee", "Drink"), implements("Tea", "Drink"), private_field("Coffee"),
           fails("IllegalArgumentException", 'r.make("Coffee", I, 4)', "Конструктор Coffee должен бросать IllegalArgumentException для размера 4"),
           eq('r.call(r.make("Coffee", I, 3), "price", NO)', 200, "Проверь цену кофе"),
           eq('r.call(r.make("Tea", NO), "price", NO)', 90, "Чай стоит 90"),
           fails("IllegalArgumentException", 'r.stat("Barista", "make", SI, "milk", 1)', "Для неизвестного напитка make должен бросать IllegalArgumentException")),
    [("размер 3 не принимается", M9, C9.replace("size > 3", "size >= 3")),
     ("неизвестный напиток считается чаем", M9, C9.replace('throw new IllegalArgumentException("Unknown drink: " + kind);', 'return new Tea();')),
     ("цена кофе без первой ступени", M9, C9.replace("120 + (size - 1) * 40", "120 + size * 40"))],
))

# ───────── 10. Парковка торгового центра: static-счётчик, повторный въезд, HashSet ─────────
C10 = '''class Vehicle {
    static int count = 0;
    private String plate;
    private int hours;

    Vehicle(String plate, int hours) {
        this.plate = plate;
        this.hours = hours;
        count++;
    }

    String getPlate() { return plate; }

    int getHours() { return hours; }

    int fee() {
        if (hours <= 1) return 0;
        return (hours - 1) * 50;
    }
}

class Truck extends Vehicle {
    Truck(String plate, int hours) { super(plate, hours); }

    @Override
    int fee() { return getHours() * 150; }
}'''
M10 = '''Set<String> inside = new HashSet<>();
List<Vehicle> parked = new ArrayList<>();
for (int i = 0; i < plates.length; i++) {
    try {
        if (inside.contains(plates[i])) throw new IllegalArgumentException("Already inside: " + plates[i]);
        inside.add(plates[i]);
        if (kinds[i].equals("truck")) parked.add(new Truck(plates[i], hours[i]));
        else parked.add(new Vehicle(plates[i], hours[i]));
    } catch (IllegalArgumentException e) {
        System.out.println(e.getMessage());
    }
}
int total = 0;
for (Vehicle vehicle : parked) {
    System.out.println(vehicle.getPlate() + " " + vehicle.fee());
    total += vehicle.fee();
}
System.out.println("Total: " + total);
System.out.println("Vehicles: " + Vehicle.count);'''
TASKS.append(task(
    "java-zach44-parking", "Парковка торгового центра",
    [("String[]", "plates"), ("String[]", "kinds"), ("int[]", "hours")],
    {"plates": '{"A1", "B2", "A1", "C3"}', "kinds": '{"car", "truck", "car", "car"}', "hours": "{3, 2, 1, 1}"},
    [{"plates": "{}", "kinds": "{}", "hours": "{}"},
     {"plates": '{"T9", "T9", "T9"}', "kinds": '{"truck", "car", "truck"}', "hours": "{1, 5, 2}"},
     {"plates": '{"X1", "Y2"}', "kinds": '{"car", "car"}', "hours": "{0, 2}"},
     {"plates": '{"K7", "M8", "K8"}', "kinds": '{"car", "truck", "truck"}', "hours": "{10, 0, 3}"}],
    'Посчитай плату за парковку для каждой машины и общую сумму. Камера иногда ошибается и записывает уже въехавшую машину ещё раз: такую запись нужно отбросить.\n\nМассивы одинаковой длины. Для записи с индексом `i` номер машины записан в `plates[i]`, вид — в `kinds[i]` (`"truck"` — грузовик, любое другое значение — легковая), число часов стоянки — в `hours[i]`. Часы неотрицательные.',
    [
        'После `Solution` объяви класс `Vehicle` без `public`. Конструктор `Vehicle(String plate, int hours)` сохраняет номер и часы в приватных полях. Методы `String getPlate()` и `int getHours()` возвращают их.',
        'Добавь общее для всех машин поле `static int count` и увеличивай его на один в конструкторе.',
        'Метод `int fee()` в `Vehicle`: первый час бесплатный, каждый следующий стоит 50 рублей. Например, 1 час стоит 0, а 4 часа — 150.',
        'Создай наследника `Truck` с конструктором `Truck(String plate, int hours)`, который вызывает родительский. Переопредели `fee()` с `@Override`: грузовик платит 150 рублей за каждый час, бесплатного часа у него нет.',
        'В `main` храни номера въехавших машин в `HashSet<String>`. Если номер уже есть, брось `IllegalArgumentException` с сообщением `Already inside: <номер>`, поймай его в том же цикле и выведи сообщение. Машину для такой записи не создавай.',
        'Остальные машины нужного класса сохраняй в `ArrayList<Vehicle>`. Затем выведи `<номер> <плата>` для каждой машины, потом `Total: <сумма плат>` и `Vehicles: <значение Vehicle.count>`.',
    ],
    "Исключение можно бросить и поймать в одном методе: `throw` сразу переносит выполнение в подходящий `catch`.",
    M10, C10,
    checks(exist("Vehicle", "Truck"), extends("Truck", "Vehicle"), private_field("Vehicle"), static_int("Vehicle", "count"), declares("Truck", "fee"),
           eq('r.call(r.make("Vehicle", SI, "X", 1), "fee", NO)', 0, "Первый час для легковой машины бесплатный"),
           eq('r.call(r.make("Vehicle", SI, "X", 4), "fee", NO)', 150, "Проверь плату легковой машины"),
           eq('r.call(r.make("Truck", SI, "X", 2), "fee", NO)', 300, "Грузовик платит 150 за каждый час")),
    [("первый час платный", M10, C10.replace("        if (hours <= 1) return 0;\n        return (hours - 1) * 50;", "        return hours * 50;")),
     ("повторный номер не отсекается", M10.replace('        if (inside.contains(plates[i])) throw new IllegalArgumentException("Already inside: " + plates[i]);\n', "")),
     ("грузовик со льготным первым часом", M10, C10.replace("return getHours() * 150;", "if (getHours() <= 1) return 0; return (getHours() - 1) * 150;"))],
    reset='setStatic("Vehicle", "count", 0);',
))
