# Задачи для зачёта · аттестация по всем темам

По каждому языку десять сюжетов, у каждого своя структура решения. Java охватывает темы 1–44 (до throw/throws), Python — темы 1–52 (до raise). Каждая задача требует классов с наследованием или интерфейсом, коллекции, цикла с условиями и обработки исключений. Рассчитаны примерно на 20–25 минут.

## Содержание

- **Java** — [Прокат велосипедов](#java-zach44-bike-rental), [Билеты в кино](#java-zach44-cinema), [Банковский счёт](#java-zach44-bank), [Курьерская доставка](#java-zach44-courier), [Абонементы фитнес-клуба](#java-zach44-fitness), [Бронирования гостиницы](#java-zach44-hotel), [Склад магазина](#java-zach44-store), [Турнир по дартсу](#java-zach44-tournament), [Заказы кофейни](#java-zach44-coffee), [Парковка торгового центра](#java-zach44-parking).
- **Python** — [Штрафы библиотеки](#py-zach52-library), [Метеостанция](#py-zach52-weather), [Корзина магазина](#py-zach52-shop), [Транспортные карты](#py-zach52-transport), [Олимпиада по информатике](#py-zach52-olympiad), [Корм в зоопарке](#py-zach52-zoo), [Регистрация на форуме](#py-zach52-logins), [Билеты на концерт](#py-zach52-concert), [Заправочная станция](#py-zach52-fuel), [Забег на стадионе](#py-zach52-race).

## Зачёт · Java

<a id="java-zach44-bike-rental"></a>

### 1. Прокат велосипедов

Подготовь отчёт пункта проката за день: стоимость каждой аренды, общую выручку и число принятых заявок. Заявки с ошибкой в часах не принимаются.

Массивы одинаковой длины. Для заявки с индексом `i` вид велосипеда записан в `types[i]`: `"ebike"` — электрический, любое другое значение — обычный. Число часов — в `hours[i]`. Иногда кассир вводит отрицательное число часов.

Данные уже записаны в поля класса `Solution` — `types` и `hours`:

```java
import java.util.*;

public class Solution {
    static String[] types = {"bike", "ebike", "bike", "ebike"};
    static int[] hours = {2, 1, -1, 3};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви класс `Rental` без `public`. Конструктор `Rental(int hours)` сохраняет часы в приватном поле `hours`, а метод `int getHours()` возвращает их.
2. Если часов меньше нуля, конструктор `Rental` бросает `IllegalArgumentException`. Ноль часов — допустимая заявка.
3. Добавь метод `int price()`: обычная аренда стоит 100 рублей за час. Например, 3 часа стоят 300 рублей.
4. Создай наследника `ElectricRental` с конструктором `ElectricRental(int hours)`, который передаёт часы родительскому конструктору. Переопредели `price()` с `@Override`: 150 рублей за час плюс 50 рублей за зарядку. Например, 2 часа стоят 350 рублей, а 0 часов — 50.
5. В `main` создай `List<Rental>`. Обработай заявки по порядку: создай объект нужного класса и добавь его в список. Создание оберни в `try`/`catch`. Если конструктор бросил исключение, выведи `Skipped: <индекс заявки>`, считая с нуля.
6. После всех заявок выведи `<часы> h: <цена>` для каждой аренды из списка. Цену получай вызовом `price()` у элемента списка.
7. Затем выведи `Total: <сумма цен>` и `Rentals: <число аренд в списке>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Skipped: 2
2 h: 200
1 h: 200
3 h: 500
Total: 900
Rentals: 3
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Исключение из конструктора не даёт объекту появиться — в список попадают только верные заявки. Цену получай вызовом `price()` у элемента списка: метод выберется по настоящему классу объекта.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] types = {"bike", "ebike", "bike", "ebike"};
    static int[] hours = {2, 1, -1, 3};

    public static void main(String[] args) {
        List<Rental> rentals = new ArrayList<>();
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
        System.out.println("Rentals: " + rentals.size());
    }
}

class Rental {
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
}
```

<a id="java-zach44-cinema"></a>

### 2. Билеты в кино

Посчитай выручку кинотеатра по видам билетов и общую выручку за день.

Массивы одинаковой длины. Покупка с индексом `i` — это `counts[i]` билетов вида `kinds[i]`, купленных за один раз. Количество всегда положительное. Иногда кассир вводит вид, которого нет: такая покупка не учитывается.

Данные уже записаны в поля класса `Solution` — `kinds` и `counts`:

```java
import java.util.*;

public class Solution {
    static String[] kinds = {"adult", "child", "vip", "adult"};
    static int[] counts = {2, 3, 1, 1};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви интерфейс `Ticket` с методом `int price(int count)`. Он возвращает стоимость `count` билетов одной покупки.
2. Реализуй `Ticket` в классе `AdultTicket`: каждый взрослый билет стоит 350 рублей.
3. Реализуй `Ticket` в классе `ChildTicket`: детский билет стоит 200 рублей. Если за раз купили 3 детских билета или больше, вычти из суммы покупки 100 рублей. Например, 2 билета стоят 400 рублей, а 3 — 500.
4. Объяви своё проверяемое исключение `UnknownKindException` — наследника `Exception`. Его конструктор `UnknownKindException(String message)` передаёт сообщение в `super(message)`.
5. Создай класс `Cashier` со статическим методом `static Ticket choose(String kind) throws UnknownKindException`. Для `"adult"` верни `AdultTicket`, для `"child"` — `ChildTicket`. Для любого другого вида брось `UnknownKindException` с сообщением `Unknown kind: <вид>`.
6. В `main` для каждой покупки получи билет через `Cashier.choose` и прибавь стоимость покупки к выручке её вида в `TreeMap<String, Integer>`. Поймай `UnknownKindException` и выведи его сообщение через `getMessage()`.
7. После всех покупок выведи `<вид>: <выручка>` для каждого проданного вида в алфавитном порядке. Последней строкой выведи `Total: <общая выручка>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Unknown kind: vip
adult: 1050
child: 500
Total: 1550
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`throws UnknownKindException` в заголовке метода обязывает вызывающий код поймать это исключение в `try`/`catch`. TreeMap сам хранит ключи по алфавиту.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] kinds = {"adult", "child", "vip", "adult"};
    static int[] counts = {2, 3, 1, 1};

    public static void main(String[] args) {
        Map<String, Integer> revenue = new TreeMap<>();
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
        System.out.println("Total: " + total);
    }
}

interface Ticket {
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
}
```

<a id="java-zach44-bank"></a>

### 3. Банковский счёт

Проведи операции по счёту клиента и покажи баланс после каждой. Если снятие уводит баланс ниже допустимого, банк отказывает, и баланс не меняется.

Счёт открывается с нулевым балансом. В `type` записан вид счёта: `"credit"` — кредитный, любое другое значение — обычный. В `ops` операции идут по порядку: положительное число или ноль — пополнение на эту сумму, отрицательное — снятие. Например, `-200` означает снять 200 рублей.

Данные уже записаны в поля класса `Solution` — `type` и `ops`:

```java
public class Solution {
    static String type = "credit";
    static int[] ops = {500, -200, -600, 100, -900};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви класс `Account` без `public`. Баланс храни в приватном поле `balance`, в начале он равен 0. Метод `int getBalance()` возвращает баланс.
2. Добавь метод `int limit()`, который возвращает 0 — на сколько рублей счёт может уйти в минус.
3. Добавь `void deposit(int amount)`, который прибавляет сумму к балансу, и `void withdraw(int amount)`. Если после снятия баланс стал бы меньше `-limit()`, `withdraw` бросает `IllegalArgumentException` и баланс не меняет.
4. Создай наследника `CreditAccount` и переопредели `limit()` с `@Override`, чтобы он возвращал 500. Кредитный счёт можно увести в минус до 500 рублей включительно: баланс -500 допустим, а -501 — уже нет.
5. В `main` создай счёт нужного вида в переменной типа `Account`. После успешной операции выведи `Balance: <баланс>`. При отказе выведи `Declined: <сумма снятия>` положительным числом.
6. Считай все обработанные операции, и успешные, и отклонённые: увеличивай счётчик в блоке `finally`. В конце выведи `Operations: <число>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Balance: 500
Balance: 300
Balance: -300
Balance: -200
Declined: 900
Operations: 5
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Метод `withdraw` написан один раз в `Account`, а предел он узнаёт вызовом `limit()` — у кредитного счёта сработает переопределённый вариант.

#### Эталонное решение

```java
public class Solution {
    static String type = "credit";
    static int[] ops = {500, -200, -600, 100, -900};

    public static void main(String[] args) {
        Account account;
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
        System.out.println("Operations: " + done);
    }
}

class Account {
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
}
```

<a id="java-zach44-courier"></a>

### 4. Курьерская доставка

Посчитай, сколько должен заплатить за доставку каждый отправитель. Посылки неподходящего веса служба не принимает.

В `service` указан тариф: `"express"` — срочный, любое другое значение — обычный. Тариф один для всех посылок. Массивы `clients` и `weights` одинаковой длины: посылку с индексом `i` отправляет `clients[i]`, её вес в килограммах — `weights[i]`. Один отправитель может прислать несколько посылок.

Данные уже записаны в поля класса `Solution` — `service`, `clients` и `weights`:

```java
import java.util.*;

public class Solution {
    static String service = "express";
    static String[] clients = {"Ann", "Bob", "Ann", "Kim"};
    static int[] weights = {3, 0, 12, 40};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви класс `Courier` без `public` с методом `int cost(int weight)`. Обычная доставка стоит 100 рублей за посылку плюс 20 рублей за каждый килограмм. Например, посылка весом 5 кг стоит 200 рублей.
2. Принимается вес от 1 до 30 кг включительно. Для другого веса `cost` бросает `IllegalArgumentException`.
3. Создай наследника `ExpressCourier` и переопредели `cost` с `@Override`. Срочная доставка стоит вдвое дороже обычной: умножь на 2 результат `super.cost(weight)`. Так проверка веса сработает и для срочной доставки.
4. В `main` выбери курьера по тарифу и сохрани его в переменной типа `Courier`. Для каждой посылки получи стоимость и прибавь её к сумме отправителя в `LinkedHashMap<String, Integer>`. Если посылку не приняли, выведи `Rejected: <имя> <вес>`.
5. После всех посылок выведи `<имя>: <сумма>` для каждого отправителя в порядке его первой принятой посылки. Отправитель без принятых посылок в отчёт не попадает. Последней строкой выведи `Clients: <число отправителей в отчёте>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Rejected: Bob 0
Rejected: Kim 40
Ann: 1000
Clients: 1
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`super.cost(weight)` вызывает родительский метод вместе с его проверкой — исключение пролетит и из наследника.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String service = "express";
    static String[] clients = {"Ann", "Bob", "Ann", "Kim"};
    static int[] weights = {3, 0, 12, 40};

    public static void main(String[] args) {
        Courier courier;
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
        System.out.println("Clients: " + totals.size());
    }
}

class Courier {
    int cost(int weight) {
        if (weight < 1 || weight > 30) throw new IllegalArgumentException("Bad weight");
        return 100 + weight * 20;
    }
}

class ExpressCourier extends Courier {
    @Override
    int cost(int weight) { return super.cost(weight) * 2; }
}
```

<a id="java-zach44-fitness"></a>

### 5. Абонементы фитнес-клуба

Оформи месячные абонементы фитнес-клуба и выведи стоимость каждого. Одному человеку оформляют только один абонемент.

Массивы одинаковой длины. Для заявки с индексом `i` имя клиента записано в `names[i]`, тариф — в `plans[i]` (`"vip"` или любое другое значение — обычный), число посещений — в `visits[i]`. Иногда имя забывают ввести, тогда в `names[i]` пустая строка.

Данные уже записаны в поля класса `Solution` — `names`, `plans` и `visits`:

```java
import java.util.*;

public class Solution {
    static String[] names = {"Leo", "", "Mia", "Leo"};
    static String[] plans = {"basic", "vip", "vip", "basic"};
    static int[] visits = {12, 5, 3, 4};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви класс `Member` без `public`. Конструктор `Member(String name, int visits)` сохраняет имя и число посещений в приватных полях, а метод `String getName()` возвращает имя.
2. Добавь общее для всех абонементов поле `static int created`. Если имя пустое, конструктор бросает `IllegalArgumentException`. Для верных данных он увеличивает `created` на один.
3. Метод `int fee()` в `Member` возвращает 1500 рублей и добавляет 200 рублей за каждое посещение сверх восьми. Например, 8 посещений стоят 1500, а 10 — 1900.
4. Создай наследника `VipMember` с конструктором `VipMember(String name, int visits)`, который вызывает родительский. Переопредели `fee()` с `@Override`: VIP-абонемент стоит 3000 рублей при любом числе посещений.
5. В `main` храни имена оформленных клиентов в `HashSet<String>`. Если имя заявки уже есть во множестве, выведи `Duplicate: <имя>` и ничего не создавай. Иначе создай абонемент нужного класса, добавь имя во множество и выведи `<имя> <стоимость>`. Если конструктор бросил исключение, выведи `Invalid at <индекс заявки>`.
6. Последней строкой выведи `Created: <значение Member.created>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Leo 2300
Invalid at 1
Mia 3000
Duplicate: Leo
Created: 2
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Статическое поле одно на весь класс — его увеличивает каждый успешно созданный объект, в том числе VipMember через `super(...)`.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] names = {"Leo", "", "Mia", "Leo"};
    static String[] plans = {"basic", "vip", "vip", "basic"};
    static int[] visits = {12, 5, 3, 4};

    public static void main(String[] args) {
        Set<String> seen = new HashSet<>();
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
        System.out.println("Created: " + Member.created);
    }
}

class Member {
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
}
```

<a id="java-zach44-hotel"></a>

### 6. Бронирования гостиницы

Проверь бронирования гостиницы и посчитай стоимость каждого. В конце покажи, сколько броней проверено, и самую дорогую верную бронь.

Массивы одинаковой длины. Для брони с индексом `i` тип номера записан в `rooms[i]`: `"suite"` — люкс, любое другое значение — стандартный. Число гостей — в `guests[i]`, оно не меньше одного. Число ночей — в `nights[i]`. Ошибочная бронь содержит ноль или отрицательное число ночей.

Данные уже записаны в поля класса `Solution` — `rooms`, `guests` и `nights`:

```java
import java.util.*;

public class Solution {
    static String[] rooms = {"standard", "suite", "standard"};
    static int[] guests = {2, 1, 3};
    static int[] nights = {3, 0, 2};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви интерфейс `Room` с методом `int nightPrice()` — стоимость одной ночи.
2. Класс `StandardRoom` реализует `Room`. Конструктор `StandardRoom(int guests)` сохраняет число гостей в приватном поле. Ночь стоит 2500 рублей за первого гостя и ещё 500 за каждого следующего. Например, для 3 гостей ночь стоит 3500.
3. Класс `SuiteRoom` реализует `Room`: ночь в люксе стоит 6000 рублей при любом числе гостей.
4. Объяви своё проверяемое исключение `BadNightsException` — наследника `Exception` с конструктором `BadNightsException(String message)`, который передаёт сообщение в `super(message)`.
5. Создай класс `Reception` со статическим методом `static int bill(Room room, int nights) throws BadNightsException`. Если ночей меньше одной, брось `BadNightsException` с сообщением `Bad nights`. Иначе верни цену ночи, умноженную на число ночей.
6. В `main` для каждой брони создай номер нужного класса и вызови `Reception.bill`. Выведи `Booking <индекс>: <сумма>` и сохрани сумму в `ArrayList<Integer>`. Если поймал `BadNightsException`, выведи `Booking <индекс>: <сообщение исключения>`. Индексы считай с нуля.
7. Число проверенных броней, верных и ошибочных, увеличивай в блоке `finally`. После всех броней выведи `Checked: <число>`. Последней строкой выведи `Max: <наибольшая сумма>`, а если верных броней не было — `No bills`.

#### Пример

Для значений из заготовки программа выводит:

```text
Booking 0: 9000
Booking 1: Bad nights
Booking 2: 7000
Checked: 3
Max: 9000
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Метод `bill` работает с любым номером через интерфейс `Room` и не знает, люкс это или стандартный номер.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] rooms = {"standard", "suite", "standard"};
    static int[] guests = {2, 1, 3};
    static int[] nights = {3, 0, 2};

    public static void main(String[] args) {
        List<Integer> bills = new ArrayList<>();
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
        }
    }
}

interface Room {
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
}
```

<a id="java-zach44-store"></a>

### 7. Склад магазина

Проведи операции склада по порядку и покажи остаток каждого товара. Продать больше, чем есть на складе, нельзя.

В `fresh` перечислены скоропортящиеся товары. Массивы `names` и `deltas` одинаковой длины и описывают операции: в `names[i]` название товара, в `deltas[i]` изменение количества. Поступление положительное, продажа отрицательная. Сначала на складе нет ни одного товара.

Данные уже записаны в поля класса `Solution` — `fresh`, `names` и `deltas`:

```java
import java.util.*;

public class Solution {
    static String[] fresh = {"milk", "bread"};
    static String[] names = {"milk", "bread", "milk", "salt", "bread"};
    static int[] deltas = {10, 5, -4, 3, -8};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви класс `Product` без `public`. Конструктор `Product(String name)` сохраняет название в приватном поле. Количество тоже хранится в приватном поле и сначала равно 0. Добавь методы `String getName()` и `int getQty()`.
2. Метод `void change(int delta)` прибавляет `delta` к количеству. Если количество стало бы отрицательным, метод бросает `IllegalArgumentException` с сообщением `Not enough <название>` и количество не меняет.
3. Метод `String label()` в `Product` возвращает название. Создай наследника `FreshProduct` и переопредели `label()` с `@Override`: он возвращает название и ` (fresh)`, например `milk (fresh)`.
4. В `main` собери названия скоропортящихся товаров в `HashSet<String>`. Товары храни в `TreeMap<String, Product>` по названию. Когда товар встречается впервые, создай объект нужного класса. Товар остаётся в учёте, даже если его первая операция не удалась.
5. Для каждой операции вызови `change`. Если метод бросил исключение, выведи `Error: <сообщение исключения>`.
6. После всех операций выведи `<label()>: <количество>` для каждого товара по алфавиту названий.

#### Пример

Для значений из заготовки программа выводит:

```text
Error: Not enough bread
bread (fresh): 5
milk (fresh): 6
salt: 3
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Сообщение исключения задаётся при `throw new IllegalArgumentException("...")` и читается через `e.getMessage()`.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] fresh = {"milk", "bread"};
    static String[] names = {"milk", "bread", "milk", "salt", "bread"};
    static int[] deltas = {10, 5, -4, 3, -8};

    public static void main(String[] args) {
        Set<String> freshNames = new HashSet<>();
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
        for (Product product : stock.values()) System.out.println(product.label() + ": " + product.getQty());
    }
}

class Product {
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
}
```

<a id="java-zach44-tournament"></a>

### 8. Турнир по дартсу

Подведи итоги турнира по дартсу: посчитай очки каждого игрока и определи победителя.

Игроки из `names` бросают по очереди, в массиве хотя бы одно имя. Раунд `rounds[j]` принадлежит игроку с индексом `j % names.length`. Например, при двух игроках раунды 0, 2, 4 бросает первый, а 1, 3, 5 — второй. В `pro` записано имя профессионала, оно может не совпасть ни с одним игроком. Судья иногда записывает ошибочные очки.

Данные уже записаны в поля класса `Solution` — `names`, `pro` и `rounds`:

```java
import java.util.*;

public class Solution {
    static String[] names = {"Zoe", "Max"};
    static String pro = "Max";
    static int[] rounds = {7, 10, 12, 10, 5, -1};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви класс `Player` без `public`. Конструктор `Player(String name)` сохраняет имя в приватном поле. Сумма очков тоже хранится в приватном поле и сначала равна 0. Добавь методы `String getName()` и `int getScore()`.
2. Метод `int bonus(int points)` возвращает очки раунда без изменений. Метод `void addRound(int points)` бросает `IllegalArgumentException`, если очков меньше 0 или больше 10. Иначе он прибавляет к сумме результат `bonus(points)`.
3. Создай наследника `ProPlayer` и переопредели `bonus` с `@Override`. За идеальный раунд в 10 очков профессионал получает 20, за остальные — столько, сколько выбил.
4. В `main` создай `List<Player>` в порядке `names`: для имени из `pro` — `ProPlayer`, для остальных — `Player`. Раздай раунды по очереди. Если `addRound` бросил исключение, выведи `Invalid: <имя> <очки>`. Ошибочный раунд всё равно считается ходом этого игрока.
5. Выведи `<имя>: <сумма>` для каждого игрока в исходном порядке. Затем выведи `Winner: <имя игрока с наибольшей суммой>`. При равенстве побеждает тот, кто стоит в `names` раньше.

#### Пример

Для значений из заготовки программа выводит:

```text
Invalid: Zoe 12
Invalid: Max -1
Zoe: 12
Max: 40
Winner: Max
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`addRound` написан только в `Player`, но вызывает `bonus` — у профессионала сработает его вариант.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] names = {"Zoe", "Max"};
    static String pro = "Max";
    static int[] rounds = {7, 10, 12, 10, 5, -1};

    public static void main(String[] args) {
        List<Player> players = new ArrayList<>();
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
        System.out.println("Winner: " + best.getName());
    }
}

class Player {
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
}
```

<a id="java-zach44-coffee"></a>

### 9. Заказы кофейни

Обработай заказы кофейни: посчитай, сколько продано каждого напитка и сколько денег получено.

Массивы одинаковой длины. В `orders[i]` записан напиток, в `sizes[i]` — размер стакана. Кофе бывает размеров 1, 2 и 3. Размер чая не важен, чай принимается с любым размером. В заказах встречаются ошибки: неизвестный напиток или неверный размер кофе.

Данные уже записаны в поля класса `Solution` — `orders` и `sizes`:

```java
import java.util.*;

public class Solution {
    static String[] orders = {"coffee", "tea", "coffee", "cocoa"};
    static int[] sizes = {2, 1, 4, 1};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви интерфейс `Drink` с методом `int price()`.
2. Класс `Coffee` реализует `Drink` и хранит размер в приватном поле. Конструктор `Coffee(int size)` бросает `IllegalArgumentException` с сообщением `Bad size: <размер>`, если размер не от 1 до 3. Кофе стоит 120 рублей и ещё 40 за каждую ступень после первой: размер 1 — 120, 2 — 160, 3 — 200.
3. Класс `Tea` реализует `Drink` и стоит 90 рублей.
4. Создай класс `Barista` со статическим методом `static Drink make(String kind, int size)`. Для `"coffee"` верни новый `Coffee(size)`, для `"tea"` — новый `Tea`. Для другого названия брось `IllegalArgumentException` с сообщением `Unknown drink: <название>`.
5. В `main` получи напиток для каждого заказа через `Barista.make`. Для верного заказа прибавь цену к выручке и увеличь счётчик напитка в `TreeMap<String, Integer>` на один. Для ошибочного заказа выведи сообщение исключения.
6. После всех заказов выведи `<напиток>: <число>` для каждого проданного напитка по алфавиту. Последней строкой выведи `Revenue: <выручка>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Bad size: 4
Unknown drink: cocoa
coffee: 1
tea: 1
Revenue: 250
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Исключение из конструктора `Coffee` пролетает через `Barista.make` и ловится в `main` тем же `catch`.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] orders = {"coffee", "tea", "coffee", "cocoa"};
    static int[] sizes = {2, 1, 4, 1};

    public static void main(String[] args) {
        Map<String, Integer> counts = new TreeMap<>();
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
        System.out.println("Revenue: " + revenue);
    }
}

interface Drink {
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
}
```

<a id="java-zach44-parking"></a>

### 10. Парковка торгового центра

Посчитай плату за парковку для каждой машины и общую сумму. Камера иногда ошибается и записывает уже въехавшую машину ещё раз: такую запись нужно отбросить.

Массивы одинаковой длины. Для записи с индексом `i` номер машины записан в `plates[i]`, вид — в `kinds[i]` (`"truck"` — грузовик, любое другое значение — легковая), число часов стоянки — в `hours[i]`. Часы неотрицательные.

Данные уже записаны в поля класса `Solution` — `plates`, `kinds` и `hours`:

```java
import java.util.*;

public class Solution {
    static String[] plates = {"A1", "B2", "A1", "C3"};
    static String[] kinds = {"car", "truck", "car", "car"};
    static int[] hours = {3, 2, 1, 1};

    public static void main(String[] args) {
        // Напиши решение здесь
    }
}
```

Ответ выводит метод `main`, а данные он берёт из этих полей. Не меняй и не удаляй их: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. После `Solution` объяви класс `Vehicle` без `public`. Конструктор `Vehicle(String plate, int hours)` сохраняет номер и часы в приватных полях. Методы `String getPlate()` и `int getHours()` возвращают их.
2. Добавь общее для всех машин поле `static int count` и увеличивай его на один в конструкторе.
3. Метод `int fee()` в `Vehicle`: первый час бесплатный, каждый следующий стоит 50 рублей. Например, 1 час стоит 0, а 4 часа — 150.
4. Создай наследника `Truck` с конструктором `Truck(String plate, int hours)`, который вызывает родительский. Переопредели `fee()` с `@Override`: грузовик платит 150 рублей за каждый час, бесплатного часа у него нет.
5. В `main` храни номера въехавших машин в `HashSet<String>`. Если номер уже есть, брось `IllegalArgumentException` с сообщением `Already inside: <номер>`, поймай его в том же цикле и выведи сообщение. Машину для такой записи не создавай.
6. Остальные машины нужного класса сохраняй в `ArrayList<Vehicle>`. Затем выведи `<номер> <плата>` для каждой машины, потом `Total: <сумма плат>` и `Vehicles: <значение Vehicle.count>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Already inside: A1
A1 100
B2 300
C3 0
Total: 400
Vehicles: 3
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Исключение можно бросить и поймать в одном методе: `throw` сразу переносит выполнение в подходящий `catch`.

#### Эталонное решение

```java
import java.util.*;

public class Solution {
    static String[] plates = {"A1", "B2", "A1", "C3"};
    static String[] kinds = {"car", "truck", "car", "car"};
    static int[] hours = {3, 2, 1, 1};

    public static void main(String[] args) {
        Set<String> inside = new HashSet<>();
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
        System.out.println("Vehicles: " + Vehicle.count);
    }
}

class Vehicle {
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
}
```

## Зачёт · Python

<a id="py-zach52-library"></a>

### 1. Штрафы библиотеки

Посчитай штрафы за просроченные книги. Сначала выведи штраф по каждой принятой записи, затем сколько книг оштрафовано и общую сумму штрафов.

В `loans` каждая запись — кортеж `(название, дней просрочки, редкая ли книга)`. Ноль дней значит, что книгу сдали вовремя. Библиотекарь иногда ошибается и вводит отрицательное число дней.

В заготовке уже есть переменная `loans`:

```python
loans = [("Dune", 2, False), ("Atlas", 1, True), ("Emma", -3, False), ("Ulysses", 0, True)]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Loan`. Конструктор `__init__(self, title, days_late)` сохраняет название в `self.title`, а число дней просрочки — в `self.days_late`.
2. Добавь в класс `Loan` атрибут класса `daily_fine = 10` — штраф за один день. Если дней меньше нуля, конструктор бросает `ValueError` с сообщением `Bad days: <название>`.
3. Метод `fine()` возвращает дни просрочки, умноженные на `Loan.daily_fine`. Например, за 2 дня штраф 20.
4. Создай наследника `RareLoan`. Его `fine()` втрое больше обычного: умножь на 3 результат `super().fine()`.
5. Создай объекты по порядку записей: для редкой книги — `RareLoan`, для остальных — `Loan`. Если конструктор бросил исключение, выведи его сообщение. Затем для каждой принятой книги выведи `<название>: <штраф>`.
6. Генератором списка собери штрафы больше нуля. Выведи `Fined: <сколько таких штрафов>, total: <их сумма>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Bad days: Emma
Dune: 20
Atlas: 30
Ulysses: 0
Fined: 2, total: 50
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Кортеж из трёх элементов можно разобрать прямо в заголовке цикла: `for title, days, rare in loans:`.

#### Эталонное решение

```python
loans = [("Dune", 2, False), ("Atlas", 1, True), ("Emma", -3, False), ("Ulysses", 0, True)]
class Loan:
    daily_fine = 10

    def __init__(self, title, days_late):
        if days_late < 0:
            raise ValueError(f"Bad days: {title}")
        self.title = title
        self.days_late = days_late

    def fine(self):
        return self.days_late * Loan.daily_fine


class RareLoan(Loan):
    def fine(self):
        return super().fine() * 3


accepted = []
for title, days, rare in loans:
    try:
        if rare:
            accepted.append(RareLoan(title, days))
        else:
            accepted.append(Loan(title, days))
    except ValueError as error:
        print(error)
for loan in accepted:
    print(f"{loan.title}: {loan.fine()}")
fines = [loan.fine() for loan in accepted if loan.fine() > 0]
print(f"Fined: {len(fines)}, total: {sum(fines)}")
```

<a id="py-zach52-weather"></a>

### 2. Метеостанция

Обработай замеры температуры от станций. Покажи, сколько замеров проверено, и для каждого города наименьшую и наибольшую температуру по Цельсию.

В `readings` каждый замер — кортеж `(город, значение, шкала)`. Шкала `"C"` означает градусы Цельсия, `"F"` — Фаренгейта. Значения целые. На Земле температура бывает от -90 до 60 °C включительно, всё остальное — сбой датчика.

В заготовке уже есть переменная `readings`:

```python
readings = [("Oslo", -5, "C"), ("Rome", 77, "F"), ("Oslo", 3, "C"), ("Rome", 500, "F"), ("Oslo", 14, "F")]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Reading`. Конструктор `__init__(self, city, value)` сохраняет город в `self.city`, а значение — в `self.value`. Метод `celsius()` возвращает `self.value`.
2. Создай наследника `FahrenheitReading` и переопредели `celsius()`: верни `(self.value - 32) * 5 // 9`. Например, 77 °F — это 25 °C.
3. Добавь в `Reading` метод `check()`. Он берёт температуру через `self.celsius()` и бросает `ValueError` с сообщением `Impossible value in <город>`, если она меньше -90 или больше 60.
4. Для каждого замера создай объект нужного класса и вызови `check()`. Если `check()` бросил исключение, выведи его сообщение: такой замер в отчёт не попадает. Для верного замера добавь `celsius()` в список своего города в словаре.
5. Все замеры, верные и неверные, считай в блоке `finally`. После обработки выведи `Checked: <число>`.
6. Затем выведи `<город>: min <наименьшая>, max <наибольшая>` для каждого города в порядке его первого верного замера.

#### Пример

Для значений из заготовки программа выводит:

```text
Impossible value in Rome
Checked: 5
Oslo: min -10, max 3
Rome: min 25, max 25
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`check()` написан только в `Reading`, но вызывает `self.celsius()` — у замера по Фаренгейту сработает его вариант.

#### Эталонное решение

```python
readings = [("Oslo", -5, "C"), ("Rome", 77, "F"), ("Oslo", 3, "C"), ("Rome", 500, "F"), ("Oslo", 14, "F")]
class Reading:
    def __init__(self, city, value):
        self.city = city
        self.value = value

    def celsius(self):
        return self.value

    def check(self):
        if self.celsius() < -90 or self.celsius() > 60:
            raise ValueError(f"Impossible value in {self.city}")


class FahrenheitReading(Reading):
    def celsius(self):
        return (self.value - 32) * 5 // 9


by_city = {}
checked = 0
for city, value, unit in readings:
    try:
        if unit == "F":
            reading = FahrenheitReading(city, value)
        else:
            reading = Reading(city, value)
        reading.check()
        if city not in by_city:
            by_city[city] = []
        by_city[city].append(reading.celsius())
    except ValueError as error:
        print(error)
    finally:
        checked += 1
print(f"Checked: {checked}")
for city in by_city:
    values = by_city[city]
    print(f"{city}: min {min(values)}, max {max(values)}")
```

<a id="py-zach52-shop"></a>

### 3. Корзина магазина

Посчитай стоимость корзины интернет-магазина и стоимость доставки.

В `cart` каждая позиция — кортеж `(товар, цена, количество)`, названия товаров не повторяются. Во множестве `sale` перечислены товары со скидкой 20%. Количество иногда вводят неверно: ноль или меньше. Такая позиция в заказ не попадает.

В заготовке уже есть переменные `cart` и `sale`:

```python
cart = [("lamp", 1200, 2), ("mug", 300, 0), ("rug", 900, 1)]
sale = {"rug", "vase"}
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Item`. Конструктор `__init__(self, name, price, qty)` сохраняет название, цену и количество в `self.name`, `self.price` и `self.qty`.
2. Сделай количество свойством `qty` через `@property` с сеттером. Сеттер бросает `ValueError` с сообщением `Bad quantity for <товар>`, если количество меньше 1. Строка `self.qty = qty` в конструкторе тоже пройдёт через сеттер.
3. Метод `total()` возвращает цену, умноженную на количество.
4. Создай наследника `SaleItem`. Его `total()` возвращает `super().total() * 80 // 100`. Например, товар за 625 рублей со скидкой стоит 500.
5. Создай объекты в порядке корзины: товар из `sale` — `SaleItem`, остальные — `Item`. Если создание не удалось, выведи сообщение исключения.
6. Для каждой принятой позиции выведи `<товар>: <сумма>`. Генератором списка собери суммы всех принятых позиций и выведи `Sum: <итого>`.
7. Если итог 3000 рублей или больше, выведи `Free delivery`, иначе `Delivery: 300`.

#### Пример

Для значений из заготовки программа выводит:

```text
Bad quantity for mug
lamp: 2400
rug: 720
Sum: 3120
Free delivery
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Проверка в сеттере срабатывает уже в конструкторе при `self.qty = qty`. Проверять товар на скидку удобно через `in` по множеству.

#### Эталонное решение

```python
cart = [("lamp", 1200, 2), ("mug", 300, 0), ("rug", 900, 1)]
sale = {"rug", "vase"}
class Item:
    def __init__(self, name, price, qty):
        self.name = name
        self.price = price
        self.qty = qty

    @property
    def qty(self):
        return self._qty

    @qty.setter
    def qty(self, value):
        if value <= 0:
            raise ValueError(f"Bad quantity for {self.name}")
        self._qty = value

    def total(self):
        return self.price * self.qty


class SaleItem(Item):
    def total(self):
        return super().total() * 80 // 100


items = []
for name, price, qty in cart:
    try:
        if name in sale:
            items.append(SaleItem(name, price, qty))
        else:
            items.append(Item(name, price, qty))
    except ValueError as error:
        print(error)
for item in items:
    print(f"{item.name}: {item.total()}")
totals = [item.total() for item in items]
amount = sum(totals)
print(f"Sum: {amount}")
if amount >= 3000:
    print("Free delivery")
else:
    print("Delivery: 300")
```

<a id="py-zach52-transport"></a>

### 4. Транспортные карты

Обработай события турникетов и покажи баланс каждой транспортной карты.

В `events` каждое событие — кортеж `(действие, номер карты, сумма)`. Действие `"top"` пополняет карту на сумму, `"ride"` — поездка, сумма у неё 0. Во множестве `students` перечислены номера студенческих карт. Обычная карта появляется при первом пополнении, а поездка по карте, которой ещё нет, — ошибка. Все карты сначала пустые.

В заготовке уже есть переменные `students` и `events`:

```python
students = {"S2"}
events = [("top", "A1", 120), ("ride", "A1", 0), ("ride", "Z5", 0), ("ride", "S2", 0), ("top", "S2", 30), ("ride", "S2", 0), ("ride", "A1", 0), ("ride", "A1", 0)]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Card`. Конструктор `__init__(self, number)` сохраняет номер карты в `self.number` и задаёт `self.balance = 0`.
2. Добавь в класс `Card` атрибут класса `fare = 50` — цена поездки.
3. Метод `price()` возвращает `Card.fare`. Метод `top_up(amount)` пополняет баланс. Метод `ride()` списывает `price()`, а если денег не хватает, бросает `ValueError` с сообщением `Card <номер>: not enough money` и баланс не меняет.
4. Создай наследника `StudentCard`. Его `price()` вдвое меньше: `super().price() // 2`, то есть 25 рублей.
5. Храни карты в словаре по номеру. Сначала создай `StudentCard` для каждого номера из `students`. Обычную `Card` создай при первом пополнении номера, которого ещё нет в словаре.
6. Обработай события по порядку. Для поездки бери карту из словаря как `cards[number]`. Если такой карты нет, Python бросит `KeyError`: поймай его отдельным `except KeyError` и выведи `Card <номер>: unknown`.
7. После успешной поездки выведи `Card <номер>: ride, left <баланс>`. Ошибку `ValueError` из `ride()` поймай в своём `except` и выведи её сообщение. После пополнения ничего не выводи.
8. Генератором списка собери строки `<номер>=<баланс>` для всех карт по возрастанию номера. Выведи `Balances: ` и эти строки через запятую с пробелом.

#### Пример

Для значений из заготовки программа выводит:

```text
Card A1: ride, left 70
Card Z5: unknown
Card S2: not enough money
Card S2: ride, left 5
Card A1: ride, left 20
Card A1: not enough money
Balances: A1=20, S2=5
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`sorted(cards)` перебирает ключи словаря по алфавиту, а `", ".join(...)` склеивает список строк.

#### Эталонное решение

```python
students = {"S2"}
events = [("top", "A1", 120), ("ride", "A1", 0), ("ride", "Z5", 0), ("ride", "S2", 0), ("top", "S2", 30), ("ride", "S2", 0), ("ride", "A1", 0), ("ride", "A1", 0)]
class Card:
    fare = 50

    def __init__(self, number):
        self.number = number
        self.balance = 0

    def price(self):
        return Card.fare

    def top_up(self, amount):
        self.balance += amount

    def ride(self):
        if self.balance < self.price():
            raise ValueError(f"Card {self.number}: not enough money")
        self.balance -= self.price()


class StudentCard(Card):
    def price(self):
        return super().price() // 2


cards = {}
for number in students:
    cards[number] = StudentCard(number)
for action, number, amount in events:
    try:
        if action == "top":
            if number not in cards:
                cards[number] = Card(number)
            cards[number].top_up(amount)
        else:
            card = cards[number]
            card.ride()
            print(f"Card {number}: ride, left {card.balance}")
    except KeyError:
        print(f"Card {number}: unknown")
    except ValueError as error:
        print(error)
balances = [f"{number}={cards[number].balance}" for number in sorted(cards)]
print("Balances: " + ", ".join(balances))
```

<a id="py-zach52-olympiad"></a>

### 5. Олимпиада по информатике

Выставь оценки участникам олимпиады и посчитай, сколько разных оценок получилось.

В `results` каждая строка имеет вид `"Имя: баллы"`, имена не повторяются. В баллах бывают опечатки: не число или число вне диапазона от 0 до 100. В `judge` указано, кто проверяет работы: `"kind"`, `"strict"` или `"robot"`.

В заготовке уже есть переменные `judge` и `results`:

```python
judge = "strict"
results = ["Ann: 90", "Bob: 97", "Cid: x7", "Dan: 120", "Eva: 55"]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Judge` с методом `grade(score)`. Он возвращает 5 от 85 баллов, 4 от 70, 3 от 50 и 2 за меньший результат.
2. Добавь в начало `grade` проверку: если баллов меньше 0 или больше 100, метод бросает `ValueError` с сообщением `Bad score: <баллы>`.
3. Создай наследника `StrictJudge`. Получи обычную оценку через `super().grade(score)`. Пятёрку оставь только от 95 баллов, а при 85–94 баллах поставь 4.
4. Создай класс `Robot` без наследования, но тоже с методом `grade(score)`. Он делает ту же проверку диапазона, ставит 5 только за 100 баллов, а за всё остальное — 2.
5. Положи по одному проверяющему в словарь с ключами `"kind"`, `"strict"` и `"robot"` и выбери проверяющего по `judge`.
6. Каждую строку раздели по двоеточию, у имени убери пробелы по краям, баллы переведи через `int(...)`. Если перевод бросил `ValueError`, выведи `<имя>: not a number` и переходи к следующей строке. Ошибку диапазона из `grade` поймай и выведи `<имя>: <сообщение исключения>`.
7. Выведи `<имя> -> <оценка>` для всех оценённых участников в порядке строк. Последней строкой выведи `Different grades: <число разных оценок>` — посчитай его через множество.

#### Пример

Для значений из заготовки программа выводит:

```text
Cid: not a number
Dan: Bad score: 120
Ann -> 4
Bob -> 5
Eva -> 3
Different grades: 3
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Объекту из словаря неважно, наследник он `Judge` или нет: достаточно, что у него есть метод `grade` — это утиная типизация.

#### Эталонное решение

```python
judge = "strict"
results = ["Ann: 90", "Bob: 97", "Cid: x7", "Dan: 120", "Eva: 55"]
class Judge:
    def grade(self, score):
        if score < 0 or score > 100:
            raise ValueError(f"Bad score: {score}")
        if score >= 85:
            return 5
        if score >= 70:
            return 4
        if score >= 50:
            return 3
        return 2


class StrictJudge(Judge):
    def grade(self, score):
        result = super().grade(score)
        if result == 5 and score < 95:
            return 4
        return result


class Robot:
    def grade(self, score):
        if score < 0 or score > 100:
            raise ValueError(f"Bad score: {score}")
        return 5 if score == 100 else 2


judges = {"kind": Judge(), "strict": StrictJudge(), "robot": Robot()}
grades = {}
for line in results:
    name, text = line.split(":")
    name = name.strip()
    try:
        score = int(text)
    except ValueError:
        print(f"{name}: not a number")
        continue
    try:
        grades[name] = judges[judge].grade(score)
    except ValueError as error:
        print(f"{name}: {error}")
for name in grades:
    print(f"{name} -> {grades[name]}")
print(f"Different grades: {len(set(grades.values()))}")
```

<a id="py-zach52-zoo"></a>

### 6. Корм в зоопарке

Составь дневную норму корма для зоопарка: сколько нужно каждому животному и сколько всего уходит на каждый вид питания.

В `animals` каждая запись — кортеж `(кличка, вес в кг, питание)`. Питание бывает `"plants"`, `"meat"` или `"other"`. Вес иногда записывают с ошибкой: ноль или меньше.

В заготовке уже есть переменная `animals`:

```python
animals = [("Zebra", 300, "plants"), ("Lion", 190, "meat"), ("Parrot", 0, "other"), ("Goat", 40, "plants"), ("Owl", 60, "other")]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Animal`. Конструктор `__init__(self, name, weight)` сохраняет кличку в `self.name`, а вес — в `self.weight`.
2. Если вес меньше 1, конструктор бросает `ValueError` с сообщением `<кличка>: bad weight`.
3. Метод `food()` в `Animal` возвращает `weight // 20`, метод `kind()` — строку `"other"`.
4. Создай наследника `Herbivore`. Его `food()` на 2 кг больше родительского — вызови `super().food()`. Его `kind()` возвращает `"plants"`. Например, козе весом 40 кг нужно 4 кг.
5. Создай наследника `Predator`. Его `food()` возвращает `weight // 10`, а `kind()` — `"meat"`.
6. Для каждого животного создай объект нужного класса и выведи `<кличка>: <корм> kg`. При ошибке выведи сообщение исключения. Сумму корма по результату `kind()` копи в словаре.
7. Выведи `<вид>: <сумма> kg` для каждого вида в алфавитном порядке. Генератором списка выбери виды, которым нужно 10 кг или больше, и выведи `Heavy: <сколько таких видов>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Zebra: 17 kg
Lion: 19 kg
Parrot: bad weight
Goat: 4 kg
Owl: 3 kg
meat: 19 kg
other: 3 kg
plants: 21 kg
Heavy: 2
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`sorted(per_kind)` даёт ключи по алфавиту, а `dict.get(key, 0)` возвращает 0 для ещё не встреченного ключа.

#### Эталонное решение

```python
animals = [("Zebra", 300, "plants"), ("Lion", 190, "meat"), ("Parrot", 0, "other"), ("Goat", 40, "plants"), ("Owl", 60, "other")]
class Animal:
    def __init__(self, name, weight):
        if weight <= 0:
            raise ValueError(f"{name}: bad weight")
        self.name = name
        self.weight = weight

    def food(self):
        return self.weight // 20

    def kind(self):
        return "other"


class Herbivore(Animal):
    def food(self):
        return super().food() + 2

    def kind(self):
        return "plants"


class Predator(Animal):
    def food(self):
        return self.weight // 10

    def kind(self):
        return "meat"


per_kind = {}
for name, weight, diet in animals:
    try:
        if diet == "plants":
            animal = Herbivore(name, weight)
        elif diet == "meat":
            animal = Predator(name, weight)
        else:
            animal = Animal(name, weight)
        per_kind[animal.kind()] = per_kind.get(animal.kind(), 0) + animal.food()
        print(f"{animal.name}: {animal.food()} kg")
    except ValueError as error:
        print(error)
for kind in sorted(per_kind):
    print(f"{kind}: {per_kind[kind]} kg")
heavy = [kind for kind in per_kind if per_kind[kind] >= 10]
print(f"Heavy: {len(heavy)}")
```

<a id="py-zach52-logins"></a>

### 7. Регистрация на форуме

Обработай заявки на регистрацию на форуме и посчитай, сколько пользователей и администраторов зарегистрировано.

В `requests` каждая заявка — кортеж `(логин, администратор ли)`. Логины вводят как попало: с пробелами по краям и в разном регистре. `"  Mike "` и `"mike"` — один и тот же логин.

В заготовке уже есть переменная `requests`:

```python
requests = [("  Mike ", False), ("root", True), ("mike", False), ("a!b", False), ("Zo", True)]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `User`. Конструктор `__init__(self, login)` убирает пробелы по краям логина, переводит его в нижний регистр и сохраняет в `self.login`. Например, из `"  Mike "` получится `"mike"`.
2. Если в очищенном логине меньше трёх символов или есть что-то кроме букв и цифр, конструктор бросает `ValueError` с сообщением `Bad login: <очищенный логин>`. Буквы и цифры проверяет `isalnum()`.
3. Метод `role()` в `User` возвращает `"user"`, а `greeting()` — строку `<логин> (<role()>)`, например `mike (user)`.
4. Создай наследника `Admin`. Его `role()` возвращает `"admin"`, а `greeting()` — родительское приветствие из `super().greeting()` в верхнем регистре, например `ROOT (ADMIN)`.
5. Обработай заявки по порядку и храни занятые логины во множестве. Если очищенный логин уже занят, брось `ValueError` с сообщением `Taken: <логин>`. Для принятой заявки выведи `greeting()`, при ошибке — сообщение исключения.
6. Генератором списка выбери логины администраторов. Выведи `Users: <принято заявок>, admins: <из них администраторов>`.

#### Пример

Для значений из заготовки программа выводит:

```text
mike (user)
ROOT (ADMIN)
Taken: mike
Bad login: a!b
Bad login: zo
Users: 2, admins: 1
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`"  Mike ".strip().lower()` даёт `"mike"`. Своё исключение можно бросить внутри того же `try`, где его ловят.

#### Эталонное решение

```python
requests = [("  Mike ", False), ("root", True), ("mike", False), ("a!b", False), ("Zo", True)]
class User:
    def __init__(self, login):
        login = login.strip().lower()
        if len(login) < 3 or not login.isalnum():
            raise ValueError(f"Bad login: {login}")
        self.login = login

    def role(self):
        return "user"

    def greeting(self):
        return f"{self.login} ({self.role()})"


class Admin(User):
    def role(self):
        return "admin"

    def greeting(self):
        return super().greeting().upper()


taken = set()
users = []
for login, is_admin in requests:
    try:
        if is_admin:
            user = Admin(login)
        else:
            user = User(login)
        if user.login in taken:
            raise ValueError(f"Taken: {user.login}")
        taken.add(user.login)
        users.append(user)
        print(user.greeting())
    except ValueError as error:
        print(error)
admins = [user.login for user in users if user.role() == "admin"]
print(f"Users: {len(users)}, admins: {len(admins)}")
```

<a id="py-zach52-concert"></a>

### 8. Билеты на концерт

Продай билеты на концерт по заказам и посчитай выручку. Заказ продаётся целиком или не продаётся совсем.

`vip` равно `True`, если концерт проходит в малом VIP-зале. В `orders` заказы идут по порядку, каждый — кортеж `(имя, число билетов)`.

В заготовке уже есть переменные `vip` и `orders`:

```python
vip = False
orders = [("Ann", 4), ("Bob", 0), ("Cid", 5), ("Dan", 2)]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Hall` с атрибутом класса `seats = 10` — число мест. Конструктор `__init__(self)` задаёт `self.sold = 0`: проданных мест пока нет.
2. Метод `price(count)` возвращает 500 рублей за каждый билет.
3. Метод `book(name, count)` бросает `ValueError` с сообщением `<имя>: bad count`, если билетов меньше одного. Если свободных мест меньше, чем заказано, он бросает `ValueError` с сообщением `<имя>: only <свободных мест> left`.
4. Если заказ можно продать, `book` увеличивает число проданных мест и возвращает `self.price(count)`.
5. Создай наследника `VipHall` с атрибутом класса `seats = 4`. Переопредели `price`: вдвое больше `super().price(count)` и ещё 300 рублей за заказ. Например, 2 билета стоят 2300.
6. Создай зал нужного класса. Успешные заказы сохраняй в список кортежей `(имя, сумма)`, при ошибке выведи сообщение исключения. Затем выведи `<имя> pays <сумма>` для каждого кортежа.
7. Последней строкой выведи `Sold: <продано>/<мест>, revenue: <выручка>`. Выручку посчитай через `sum` по генератору списка.

#### Пример

Для значений из заготовки программа выводит:

```text
Bob: bad count
Dan: only 1 left
Ann pays 2000
Cid pays 2500
Sold: 9/10, revenue: 4500
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`self.seats` найдёт атрибут класса того зала, который создан: у `VipHall` он свой.

#### Эталонное решение

```python
vip = False
orders = [("Ann", 4), ("Bob", 0), ("Cid", 5), ("Dan", 2)]
class Hall:
    seats = 10

    def __init__(self):
        self.sold = 0

    def price(self, count):
        return count * 500

    def book(self, name, count):
        if count < 1:
            raise ValueError(f"{name}: bad count")
        if self.sold + count > self.seats:
            raise ValueError(f"{name}: only {self.seats - self.sold} left")
        self.sold += count
        return self.price(count)


class VipHall(Hall):
    seats = 4

    def price(self, count):
        return super().price(count) * 2 + 300


if vip:
    hall = VipHall()
else:
    hall = Hall()
receipts = []
for name, count in orders:
    try:
        receipts.append((name, hall.book(name, count)))
    except ValueError as error:
        print(error)
for name, cost in receipts:
    print(f"{name} pays {cost}")
print(f"Sold: {hall.sold}/{hall.seats}, revenue: {sum([cost for name, cost in receipts])}")
```

<a id="py-zach52-fuel"></a>

### 9. Заправочная станция

Подведи итоги смены на заправке: сколько продаж прошло успешно и сколько денег получено.

На станции три вида мест: `"pump"` — колонка с бензином, `"premium"` — колонка с премиальным топливом, `"charger"` — зарядка для электромобилей. В `sales` каждая продажа — кортеж `(место, количество)`, количество в литрах или киловатт-часах. Иногда оператор вводит место, которого на станции нет.

В заготовке уже есть переменная `sales`:

```python
sales = [("pump", 40), ("charger", 30), ("premium", 90), ("diesel", 10), ("premium", 20), ("charger", 0)]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Pump` с атрибутом класса `price = 60`. Метод `cost(amount)` возвращает `amount * self.price`. Например, 40 литров стоят 2400.
2. Добавь в начало `cost` проверку: если количество меньше 1 или больше 80, метод бросает `ValueError` с сообщением `Pump: bad amount <количество>`.
3. Создай наследника `PremiumPump` с атрибутом класса `price = 75`. Его `cost` на 50 рублей меньше результата `super().cost(amount)`. Ограничения и сообщение об ошибке у него те же, что у `Pump`.
4. Создай класс `Charger` без наследования, но с методом `cost(amount)`. При количестве меньше 1 он бросает `ValueError` с сообщением `Charger: bad amount <количество>`, иначе возвращает `amount * 20 + 100`. Верхнего предела у зарядки нет.
5. Положи по объекту в словарь по названию места. Для каждой продажи возьми объект как `stations[place]` и вызови у него `cost`. В `try` считай успешные продажи и выручку.
6. Ошибки двух видов обработай отдельными блоками `except`. Если места нет в словаре, Python бросит `KeyError`: выведи `Unknown place: <место>`. Если `cost` бросил `ValueError`, выведи сообщение исключения.
7. Все попытки, успешные и неудачные, считай в блоке `finally`. Выведи `Served: <успешных> of <попыток>` и `Total: <выручка>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Pump: bad amount 90
Unknown place: diesel
Charger: bad amount 0
Served: 3 of 6
Total: 4550
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Коду в цикле неважно, колонка перед ним или зарядка, — он только вызывает `cost`. `self.price` у премиальной колонки найдёт её собственный атрибут класса.

#### Эталонное решение

```python
sales = [("pump", 40), ("charger", 30), ("premium", 90), ("diesel", 10), ("premium", 20), ("charger", 0)]
class Pump:
    price = 60

    def cost(self, amount):
        if amount <= 0 or amount > 80:
            raise ValueError(f"Pump: bad amount {amount}")
        return amount * self.price


class PremiumPump(Pump):
    price = 75

    def cost(self, amount):
        return super().cost(amount) - 50


class Charger:
    def cost(self, amount):
        if amount <= 0:
            raise ValueError(f"Charger: bad amount {amount}")
        return amount * 20 + 100


stations = {"pump": Pump(), "premium": PremiumPump(), "charger": Charger()}
served = 0
attempts = 0
total = 0
for place, amount in sales:
    try:
        total += stations[place].cost(amount)
        served += 1
    except KeyError:
        print(f"Unknown place: {place}")
    except ValueError as error:
        print(error)
    finally:
        attempts += 1
print(f"Served: {served} of {attempts}")
print(f"Total: {total}")
```

<a id="py-zach52-race"></a>

### 10. Забег на стадионе

Подведи итоги забега: лучшее время каждого бегуна и сколько бегунов показали результат.

В `laps` каждая запись — кортеж `(имя, время)`, время записано строкой `"минуты:секунды"`. В кортеже `juniors` перечислены имена юниоров. Записи бывают с ошибками: буквы вместо цифр или больше 59 секунд.

В заготовке уже есть переменные `juniors` и `laps`:

```python
juniors = ("Kid",)
laps = [("Max", "5:20"), ("Kid", "6:05"), ("Max", "4:58"), ("Kid", "6:x1"), ("Ned", "7:75")]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Runner`. Конструктор `__init__(self, name)` сохраняет имя в `self.name` и задаёт пустой список времён `self.times = []`.
2. Метод `add(text)` делит строку по двоеточию и переводит обе части через `int(...)`. Если разобрать строку не удалось, Python сам бросит `ValueError`: поймай его и брось свой `ValueError` с сообщением `<имя>: bad time <строка>`. То же сообщение нужно, если секунд больше 59. Верное время добавь в список в секундах: `"5:20"` — это 320.
3. Добавь свойство `best` через `@property` — наименьшее время бегуна в секундах. Метод `category()` возвращает `"adult"`.
4. Создай наследника `JuniorRunner`, у которого `category()` возвращает `"junior"`.
5. Храни бегунов в словаре по имени. Объект нужного класса создаётся при первой записи бегуна, даже ошибочной. Для каждой записи вызови `add`, а ошибку поймай через `except ValueError` и выведи её сообщение.
6. Генератором списка выбери бегунов хотя бы с одним верным кругом. Для каждого выведи `<имя> (<категория>): <минуты>:<секунды>`, секунды всегда двумя цифрами, например `4:58` или `6:05`. Две цифры с ведущим нулём даёт формат в f-строке: `f"{seconds:02d}"` превращает 5 в `05`. Последней строкой выведи `Finished: <с результатом> of <всего бегунов>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Kid: bad time 6:x1
Ned: bad time 7:75
Max (adult): 4:58
Kid (junior): 6:05
Finished: 2 of 3
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

`int("x1")` сам бросает `ValueError` — поймай его внутри `add` и брось своё исключение с нужным сообщением. Две цифры секунд даёт f-строка `{seconds:02d}`.

#### Эталонное решение

```python
juniors = ("Kid",)
laps = [("Max", "5:20"), ("Kid", "6:05"), ("Max", "4:58"), ("Kid", "6:x1"), ("Ned", "7:75")]
class Runner:
    def __init__(self, name):
        self.name = name
        self.times = []

    def add(self, text):
        try:
            minutes, seconds = text.split(":")
            minutes = int(minutes)
            seconds = int(seconds)
        except ValueError:
            raise ValueError(f"{self.name}: bad time {text}")
        if seconds > 59:
            raise ValueError(f"{self.name}: bad time {text}")
        self.times.append(minutes * 60 + seconds)

    @property
    def best(self):
        return min(self.times)

    def category(self):
        return "adult"


class JuniorRunner(Runner):
    def category(self):
        return "junior"


runners = {}
for name, text in laps:
    if name not in runners:
        if name in juniors:
            runners[name] = JuniorRunner(name)
        else:
            runners[name] = Runner(name)
    try:
        runners[name].add(text)
    except ValueError as error:
        print(error)
finished = [name for name in runners if runners[name].times]
for name in finished:
    best = runners[name].best
    print(f"{name} ({runners[name].category()}): {best // 60}:{best % 60:02d}")
print(f"Finished: {len(finished)} of {len(runners)}")
```
