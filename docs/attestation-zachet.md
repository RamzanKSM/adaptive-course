# Задачи для зачёта · аттестация по всем темам

По каждому языку десять сюжетов, у каждого своя структура решения. Java охватывает темы 1–44 (до throw/throws), Python — темы 1–52 (до raise). Каждая задача требует классов с наследованием или интерфейсом, коллекции, цикла с условиями и обработки исключений. Рассчитаны примерно на 20–25 минут.

## Содержание

- **Java** — [Прокат велосипедов](#java-zach44-bike-rental), [Билеты в кино](#java-zach44-cinema), [Банковский счёт](#java-zach44-bank), [Курьерская доставка](#java-zach44-courier), [Абонементы фитнес-клуба](#java-zach44-fitness), [Бронирования гостиницы](#java-zach44-hotel), [Склад магазина](#java-zach44-store), [Турнир по дартсу](#java-zach44-tournament), [Заказы кофейни](#java-zach44-coffee), [Парковка торгового центра](#java-zach44-parking).
- **Python** — [Штрафы библиотеки](#py-zach52-library), [Метеостанция](#py-zach52-weather), [Корзина магазина](#py-zach52-shop), [Транспортные карты](#py-zach52-transport), [Олимпиада по информатике](#py-zach52-olympiad), [Корм в зоопарке](#py-zach52-zoo), [Регистрация на форуме](#py-zach52-logins), [Билеты на концерт](#py-zach52-concert), [Заправочная станция](#py-zach52-fuel), [Забег на стадионе](#py-zach52-race).

## Зачёт · Java

<a id="java-zach44-bike-rental"></a>

### 1. Прокат велосипедов

Пункт проката записал заявки: в `types` вид велосипеда (`"bike"` — обычный, `"ebike"` — электрический), в `hours` — число часов. Массивы одинаковой длины; в заявках бывают ошибки — отрицательное число часов.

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

1. После `Solution` создай класс `Rental` без `public` с приватным полем `hours`. Конструктор `Rental(int hours)` бросает `IllegalArgumentException`, если часов меньше нуля. Добавь метод `int getHours()` и метод `int price()`: 100 рублей за час.
2. Создай наследника `ElectricRental` с конструктором `ElectricRental(int hours)`, который вызывает конструктор родителя. Переопредели `price()` с `@Override`: 150 рублей за час плюс 50 рублей за зарядку.
3. В `main` создай список `List<Rental>`. Для каждой заявки по порядку создай объект нужного класса и добавь в список; создание оберни в `try`/`catch`: при исключении выведи `Skipped: ` и индекс заявки (с нуля).
4. Затем для каждой аренды из списка выведи `<часы> h: <цена>`. В конце выведи `Total: ` и сумму цен и `Rentals: ` и размер списка.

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

Касса кинотеатра записала покупки: в `kinds` вид билета, в `counts` — сколько билетов купили за раз. Массивы одинаковой длины, количество положительное; кассир иногда вводит несуществующий вид.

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

1. После `Solution` создай интерфейс `Ticket` с методом `int price(int count)` — стоимость `count` билетов.
2. Создай классы `AdultTicket` и `ChildTicket`, реализующие `Ticket`: взрослый билет стоит 350 рублей; детский — 200 рублей, а при покупке от 3 детских билетов за раз из суммы вычитается 100 рублей.
3. Создай класс `Cashier` со статическим методом `static Ticket choose(String kind) throws Exception`: для `"adult"` верни `AdultTicket`, для `"child"` — `ChildTicket`, иначе брось `Exception` с сообщением `Unknown kind: ` и вид.
4. В `main` для каждой покупки получи билет через `Cashier.choose` и прибавь стоимость к выручке своего вида в `TreeMap<String, Integer>`. Если `choose` бросил исключение, выведи его сообщение (`getMessage()`).
5. После обхода выведи выручку по видам в алфавитном порядке строками `<вид>: <сумма>`, затем `Total: ` и общую сумму.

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

`throws Exception` в заголовке метода обязывает вызывающий код поймать исключение в `try`/`catch`. TreeMap сам хранит ключи по алфавиту.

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
            } catch (Exception e) {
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

class Cashier {
    static Ticket choose(String kind) throws Exception {
        if (kind.equals("adult")) return new AdultTicket();
        if (kind.equals("child")) return new ChildTicket();
        throw new Exception("Unknown kind: " + kind);
    }
}
```

<a id="java-zach44-bank"></a>

### 3. Банковский счёт

Счёт открыт с нулевым балансом. В `type` записан вид счёта: `"credit"` — кредитный, любое другое — обычный. В `ops` — операции по порядку: положительное число или ноль — пополнение, отрицательное — снятие этой суммы.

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

1. После `Solution` создай класс `Account` без `public` с приватным полем `balance`, методом `int getBalance()` и методом `int limit()`, который возвращает 0 — на сколько рублей можно уйти в минус.
2. Добавь `void deposit(int amount)` и `void withdraw(int amount)`. Если после снятия баланс станет меньше `-limit()`, `withdraw` бросает `IllegalArgumentException` и баланс не меняет.
3. Создай наследника `CreditAccount` и переопредели в нём `limit()` с `@Override`: кредитный счёт можно увести в минус до 500 рублей включительно.
4. В `main` создай счёт нужного вида в переменной типа `Account`. Для каждой операции выведи `Balance: ` и баланс после неё, а при отказе — `Declined: ` и сумму снятия (положительное число).
5. Число обработанных операций считай в блоке `finally`; в конце выведи `Operations: ` и это число.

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

Служба доставки получила посылки: в `clients` имя отправителя, в `weights` вес посылки в килограммах (массивы одинаковой длины). В `service` указан тариф: `"express"` — срочный, любое другое — обычный.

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

1. После `Solution` создай класс `Courier` без `public` с методом `int cost(int weight)`: 100 рублей за посылку плюс 20 рублей за килограмм. Принимается вес от 1 до 30 кг включительно, иначе метод бросает `IllegalArgumentException`.
2. Создай наследника `ExpressCourier` и переопредели `cost` с `@Override`: срочная доставка стоит вдвое дороже обычной. Вызови в нём `super.cost(weight)`, чтобы не повторять расчёт и проверку веса.
3. В `main` выбери курьера по тарифу (переменная типа `Courier`). Для каждой посылки получи стоимость и прибавь её к сумме отправителя в `LinkedHashMap<String, Integer>`. Для отклонённой посылки выведи `Rejected: `, имя, пробел и вес.
4. Затем выведи суммы отправителей в порядке их первой принятой посылки строками `<имя>: <сумма>` и `Clients: ` — число отправителей.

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

Фитнес-клуб оформляет абонементы на месяц. Массивы одинаковой длины: в `names` имя, в `plans` тариф (`"vip"` или любой другой — обычный), в `visits` — число посещений. Иногда имя забывают ввести — тогда в `names` пустая строка.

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

1. После `Solution` создай класс `Member` без `public` со статическим полем `int created` и приватными полями имени и посещений. Конструктор `Member(String name, int visits)` бросает `IllegalArgumentException` для пустого имени, а для верных данных увеличивает `created` на 1. Добавь `String getName()`.
2. Метод `int fee()` в `Member`: 1500 рублей, а за каждое посещение сверх восьми — ещё 200 рублей.
3. Создай наследника `VipMember` с конструктором `VipMember(String name, int visits)`, вызывающим родительский, и переопредели `fee()` с `@Override`: 3000 рублей при любом числе посещений.
4. В `main` храни имена уже оформленных клиентов в `HashSet<String>`. Если имя уже есть, выведи `Duplicate: ` и имя и ничего не создавай. Иначе создай абонемент и выведи имя и стоимость через пробел; при исключении выведи `Invalid at ` и индекс.
5. В конце выведи `Created: ` и значение `Member.created`.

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

Гостиница проверяет бронирования. Массивы одинаковой длины: в `rooms` тип номера (`"suite"` — люкс, любой другой — стандартный), в `guests` число гостей (не меньше одного), в `nights` — число ночей; ошибочная бронь содержит ноль или отрицательное число ночей.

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

1. После `Solution` создай интерфейс `Room` с методом `int nightPrice()`.
2. Класс `StandardRoom` реализует `Room`, хранит число гостей в приватном поле (конструктор `StandardRoom(int guests)`) и стоит 2500 рублей за ночь плюс 500 за каждого гостя после первого. Класс `SuiteRoom` реализует `Room` и стоит 6000 рублей за ночь.
3. Создай класс `Reception` со статическим методом `static int bill(Room room, int nights) throws Exception`: если ночей меньше одной, брось `Exception` с сообщением `Bad nights`, иначе верни стоимость проживания.
4. В `main` для каждой брони выведи `Booking <индекс>: ` и сумму, а при исключении — `Booking <индекс>: ` и сообщение. Суммы сохраняй в `ArrayList<Integer>`; число проверенных броней считай в `finally` и выведи `Checked: ` и его после обхода.
5. Последней строкой выведи `Max: ` и наибольшую сумму, а если верных броней не было — `No bills`.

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
            } catch (Exception e) {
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

class Reception {
    static int bill(Room room, int nights) throws Exception {
        if (nights <= 0) throw new Exception("Bad nights");
        return room.nightPrice() * nights;
    }
}
```

<a id="java-zach44-store"></a>

### 7. Склад магазина

Магазин ведёт учёт товаров. В `fresh` перечислены скоропортящиеся товары. Массивы `names` и `deltas` одинаковой длины: это операции по порядку — название товара и изменение количества (поступление положительное, продажа отрицательная).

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

1. После `Solution` создай класс `Product` без `public` с приватными полями названия и количества (сначала 0), конструктором `Product(String name)` и методами `String getName()`, `int getQty()`.
2. Метод `void change(int delta)` меняет количество, но если оно стало бы отрицательным, бросает `IllegalArgumentException` с сообщением `Not enough ` и название товара, ничего не меняя. Метод `String label()` возвращает название.
3. Создай наследника `FreshProduct` и переопредели `label()` с `@Override`: название и ` (fresh)`.
4. В `main` собери названия скоропортящихся товаров в `HashSet<String>`, а товары храни в `TreeMap<String, Product>`: при первом упоминании создай товар нужного класса (он остаётся в учёте, даже если операция не удалась). Для каждой операции вызови `change`; при исключении выведи `Error: ` и сообщение исключения.
5. В конце выведи все товары по алфавиту строками `<label()>: <количество>`.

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

Игроки `names` (хотя бы один) бросают по очереди: раунд `j` массива `rounds` принадлежит игроку с индексом `j % names.length`. В `pro` — имя профессионала (может не совпасть ни с кем). Судья иногда записывает ошибочные очки.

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

1. После `Solution` создай класс `Player` без `public` с приватными полями имени и суммы очков, конструктором `Player(String name)`, методами `String getName()` и `int getScore()`.
2. Метод `int bonus(int points)` возвращает очки раунда как есть. Метод `void addRound(int points)` бросает `IllegalArgumentException`, если очков меньше 0 или больше 10, иначе прибавляет к сумме `bonus(points)`.
3. Создай наследника `ProPlayer` и переопредели `bonus` с `@Override`: за идеальный раунд (10 очков) профессионал получает 20, за остальные — как обычно.
4. В `main` создай список `List<Player>`: для имени из `pro` — `ProPlayer`, для остальных — `Player`. Раздай раунды по очереди; для ошибочного раунда выведи `Invalid: `, имя, пробел и очки.
5. Выведи каждого игрока строкой `<имя>: <сумма>` в исходном порядке, затем `Winner: ` и имя игрока с наибольшей суммой; при равенстве побеждает стоящий раньше.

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

Кофейня принимает заказы: массивы `orders` (напиток) и `sizes` (размер стакана) одинаковой длины. Кофе бывает размеров 1, 2 и 3; размер чая не важен. В заказах встречаются ошибки.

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

1. После `Solution` создай интерфейс `Drink` с методом `int price()`.
2. Класс `Coffee` реализует `Drink`, хранит размер в приватном поле; конструктор `Coffee(int size)` бросает `IllegalArgumentException` с сообщением `Bad size: ` и размер, если размер не от 1 до 3. Цена кофе — 120 рублей плюс 40 за каждую ступень размера после первой.
3. Класс `Tea` реализует `Drink` и стоит 90 рублей.
4. Создай класс `Barista` со статическим методом `static Drink make(String kind, int size)`: `"coffee"` — новый `Coffee(size)`, `"tea"` — новый `Tea`, иначе брось `IllegalArgumentException` с сообщением `Unknown drink: ` и название.
5. В `main` для каждого заказа получи напиток через `Barista.make`; верный заказ прибавь к выручке и к счётчику напитка в `TreeMap<String, Integer>`, для ошибочного выведи сообщение исключения. В конце выведи счётчики по алфавиту строками `<напиток>: <число>` и `Revenue: ` и выручку.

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

Камера на въезде парковки записала машины: массивы одинаковой длины `plates` (номер), `kinds` (`"truck"` — грузовик, любое другое — легковая) и `hours` (сколько часов машина простоит, неотрицательное число). Иногда камера ошибается и записывает уже въехавший номер ещё раз.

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

1. После `Solution` создай класс `Vehicle` без `public` со статическим полем `int count` и приватными полями номера и часов. Конструктор `Vehicle(String plate, int hours)` сохраняет данные и увеличивает `count` на 1. Добавь `String getPlate()` и `int getHours()`.
2. Метод `int fee()` в `Vehicle`: первый час бесплатно, каждый следующий — 50 рублей.
3. Создай наследника `Truck` с конструктором `Truck(String plate, int hours)`, вызывающим родительский, и переопредели `fee()` с `@Override`: 150 рублей за каждый час.
4. В `main` храни номера въехавших машин в `HashSet<String>`. Если номер уже есть, брось `IllegalStateException` с сообщением `Already inside: ` и номер, поймай его и выведи сообщение; машину не создавай. Остальные машины нужного класса сохраняй в `ArrayList<Vehicle>`.
5. Затем выведи для каждой машины номер и плату через пробел, `Total: ` и сумму плат и `Vehicles: ` и значение `Vehicle.count`.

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
                if (inside.contains(plates[i])) throw new IllegalStateException("Already inside: " + plates[i]);
                inside.add(plates[i]);
                if (kinds[i].equals("truck")) parked.add(new Truck(plates[i], hours[i]));
                else parked.add(new Vehicle(plates[i], hours[i]));
            } catch (IllegalStateException e) {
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

Библиотека считает штрафы за просроченные книги. В `loans` — кортежи `(название, дней просрочки, редкая ли книга)`; библиотекарь иногда ошибается и вводит отрицательное число дней.

В заготовке уже есть переменная `loans`:

```python
loans = [("Dune", 2, False), ("Atlas", 1, True), ("Emma", -3, False), ("Ulysses", 0, True)]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Loan` с атрибутом класса `daily_fine = 10` — штраф за день. Конструктор принимает название и дни просрочки и при отрицательных днях бросает `ValueError` с сообщением `Bad days: <название>`.
2. Метод `fine()` возвращает дни просрочки, умноженные на `Loan.daily_fine`.
3. Создай наследника `RareLoan`: его `fine()` втрое больше обычного — вызови `super().fine()`.
4. Создай объекты по порядку (для редкой книги — `RareLoan`); при ошибке выведи сообщение исключения. Затем для каждой принятой книги выведи `<название>: <штраф>`.
5. Генератором списка собери ненулевые штрафы и выведи `Fined: <сколько>, total: <сумма>`.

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

Станции присылают замеры: в `readings` кортежи `(город, значение, шкала)`, шкала `"C"` — градусы Цельсия, `"F"` — Фаренгейта. Значения целые; на Земле температура бывает от -90 до 60 °C, остальное — сбой датчика.

В заготовке уже есть переменная `readings`:

```python
readings = [("Oslo", -5, "C"), ("Rome", 77, "F"), ("Oslo", 3, "C"), ("Rome", 500, "F"), ("Oslo", 14, "F")]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Reading`: конструктор сохраняет город и записывает значение в свойство `celsius`. Сделай `celsius` через `@property` с сеттером: сеттер сначала переводит значение методом `convert(value)` (в `Reading` он возвращает значение как есть), а если результат меньше -90 или больше 60, бросает `ValueError` с сообщением `Impossible value in <город>`.
2. Создай наследника `FahrenheitReading`, переопредели `convert`: `(value - 32) * 5 // 9`.
3. Для каждого замера создай объект нужного класса и добавь `celsius` в список своего города в словаре (города в порядке первого верного замера). При ошибке выведи сообщение исключения. Число обработанных замеров считай в блоке `finally`.
4. Выведи `Checked: <число>`, затем по каждому городу `<город>: min <наименьшая>, max <наибольшая>`.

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

Сеттер срабатывает и в конструкторе при `self.celsius = value`, поэтому неверный объект не создаётся.

#### Эталонное решение

```python
readings = [("Oslo", -5, "C"), ("Rome", 77, "F"), ("Oslo", 3, "C"), ("Rome", 500, "F"), ("Oslo", 14, "F")]
class Reading:
    def __init__(self, city, value):
        self.city = city
        self.celsius = value

    @property
    def celsius(self):
        return self._celsius

    @celsius.setter
    def celsius(self, value):
        value = self.convert(value)
        if value < -90 or value > 60:
            raise ValueError(f"Impossible value in {self.city}")
        self._celsius = value

    def convert(self, value):
        return value


class FahrenheitReading(Reading):
    def convert(self, value):
        return (value - 32) * 5 // 9


by_city = {}
checked = 0
for city, value, unit in readings:
    try:
        if unit == "F":
            reading = FahrenheitReading(city, value)
        else:
            reading = Reading(city, value)
        if city not in by_city:
            by_city[city] = []
        by_city[city].append(reading.celsius)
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

В корзине `cart` — кортежи `(товар, цена, количество)`, названия товаров не повторяются; во множестве `sale` — товары со скидкой 20%. Количество иногда вводят неверно (ноль или меньше).

В заготовке уже есть переменные `cart` и `sale`:

```python
cart = [("lamp", 1200, 2), ("mug", 300, 0), ("rug", 900, 1)]
sale = {"rug", "vase"}
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Item`: название, цена и количество; количество сделай свойством `qty` через `@property` с сеттером, который бросает `ValueError` с сообщением `Bad quantity for <товар>`, если количество меньше 1. Метод `total()` возвращает цену, умноженную на количество.
2. Создай наследника `SaleItem`: его `total()` равен `super().total() * 80 // 100`.
3. Создай объекты по порядку корзины (товар из `sale` — `SaleItem`), при ошибке выведи сообщение исключения.
4. Генератором словаря собери `{название: total()}` и выведи строки `<товар>: <сумма>` в порядке корзины, затем `Sum: <итого>`.
5. Если итог не меньше 3000, выведи `Free delivery`, иначе `Delivery: 300`.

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
totals = {item.name: item.total() for item in items}
for name in totals:
    print(f"{name}: {totals[name]}")
amount = sum(totals.values())
print(f"Sum: {amount}")
if amount >= 3000:
    print("Free delivery")
else:
    print("Delivery: 300")
```

<a id="py-zach52-transport"></a>

### 4. Транспортные карты

Турникеты записали события `events` — кортежи `(действие, номер карты, сумма)`: `"top"` — пополнение на сумму, `"ride"` — поездка (сумма 0). Во множестве `students` — номера студенческих карт. Все карты сначала пустые.

В заготовке уже есть переменные `students` и `events`:

```python
students = {"S2"}
events = [("top", "A1", 120), ("ride", "A1", 0), ("ride", "S2", 0), ("top", "S2", 30), ("ride", "S2", 0), ("ride", "A1", 0), ("ride", "A1", 0)]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Card` с атрибутом класса `fare = 50`. Объект хранит номер и баланс (сначала 0); метод `price()` возвращает `Card.fare`, `top_up(amount)` пополняет баланс, `ride()` списывает `price()`, а если денег не хватает, бросает `ValueError` с сообщением `Card <номер>: not enough money`.
2. Создай наследника `StudentCard`, у которого `price()` вдвое меньше: `super().price() // 2`.
3. Храни карты в словаре по номеру: сначала создай `StudentCard` для всех номеров из `students`, а обычную `Card` — при первом событии с незнакомым номером.
4. Обработай события по порядку. После успешной поездки выведи `Card <номер>: ride, left <баланс>`; при ошибке выведи сообщение исключения.
5. В конце генератором списка собери строки `<номер>=<баланс>` для всех карт по возрастанию номера и выведи `Balances: ` и их через запятую с пробелом.

#### Пример

Для значений из заготовки программа выводит:

```text
Card A1: ride, left 70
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
events = [("top", "A1", 120), ("ride", "A1", 0), ("ride", "S2", 0), ("top", "S2", 30), ("ride", "S2", 0), ("ride", "A1", 0), ("ride", "A1", 0)]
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
    if number not in cards:
        cards[number] = Card(number)
    card = cards[number]
    try:
        if action == "top":
            card.top_up(amount)
        else:
            card.ride()
            print(f"Card {number}: ride, left {card.balance}")
    except ValueError as error:
        print(error)
balances = [f"{number}={cards[number].balance}" for number in sorted(cards)]
print("Balances: " + ", ".join(balances))
```

<a id="py-zach52-olympiad"></a>

### 5. Олимпиада по информатике

Результаты олимпиады пришли строками вида `"Имя: баллы"` в `results`; имена не повторяются, а в баллах бывают опечатки (не число или вне диапазона 0–100). В `judge` указано, кто проверяет: `"kind"`, `"strict"` или `"robot"`.

В заготовке уже есть переменные `judge` и `results`:

```python
judge = "strict"
results = ["Ann: 90", "Bob: 97", "Cid: x7", "Dan: 120", "Eva: 55"]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Judge` с методом `grade(score)`: при баллах вне 0–100 он бросает `ValueError` с сообщением `Bad score: <баллы>`; иначе возвращает 5 от 85 баллов, 4 от 70, 3 от 50, иначе 2.
2. Создай наследника `StrictJudge`: через `super().grade(score)` получи обычную оценку, но пятёрку ставь только от 95 баллов (иначе 4).
3. Создай класс `Robot` без наследования, но тоже с методом `grade(score)`: та же проверка диапазона, 5 только за 100 баллов, иначе 2.
4. Положи по объекту в словарь `{"kind": ..., "strict": ..., "robot": ...}` и бери проверяющего по `judge`. Каждую строку раздели по двоеточию, имя очисти от пробелов, баллы переведи `int(...)`: если перевод бросил `ValueError`, выведи `<имя>: not a number` и переходи к следующей строке. Ошибку диапазона из `grade` поймай и выведи `<имя>: <сообщение исключения>`.
5. Выведи оценки `<имя> -> <оценка>` в порядке строк, затем `Different grades: ` и число разных оценок (через множество).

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

Смотритель составляет дневную норму корма. В `animals` — кортежи `(кличка, вес в кг, питание)`: `"plants"`, `"meat"` или `"other"`. Вес иногда записывают с ошибкой — ноль или меньше.

В заготовке уже есть переменная `animals`:

```python
animals = [("Zebra", 300, "plants"), ("Lion", 190, "meat"), ("Parrot", 0, "other"), ("Goat", 40, "plants"), ("Owl", 60, "other")]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Animal`: конструктор принимает кличку и вес и при весе меньше 1 бросает `ValueError` с сообщением `<кличка>: bad weight`. Метод `food()` возвращает `weight // 20`, метод `kind()` — строку `"other"`.
2. Создай наследника `Herbivore`: `food()` на 2 кг больше родительского (через `super()`), `kind()` возвращает `"plants"`.
3. Создай наследника `Predator`: `food()` равен `weight // 10`, `kind()` возвращает `"meat"`.
4. Для каждого животного создай объект нужного класса и выведи `<кличка>: <корм> kg`; при ошибке выведи сообщение исключения. Сумму корма по виду (`kind()`) копи в словаре.
5. Выведи суммы по видам в алфавитном порядке `<вид>: <сумма> kg`. Генератором списка выбери виды, где сумма не меньше 10, и выведи `Heavy: <сколько>`.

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

Форум получил заявки на регистрацию: в `requests` кортежи `(логин, администратор ли)`. Логины вводят как попало — с пробелами по краям и в разном регистре.

В заготовке уже есть переменная `requests`:

```python
requests = [("  Mike ", False), ("root", True), ("mike", False), ("a!b", False), ("Zo", True)]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `User`: конструктор убирает пробелы по краям логина и переводит его в нижний регистр; если в нём меньше трёх символов или есть не только буквы и цифры (`isalnum()`), бросает `ValueError` с сообщением `Bad login: <очищенный логин>`.
2. У `User` методы `role()` — возвращает `"user"` — и `greeting()` — строку `<логин> (<role()>)`.
3. Создай наследника `Admin`: `role()` возвращает `"admin"`, а `greeting()` — родительское приветствие (через `super()`) в верхнем регистре.
4. Обработай заявки по порядку, храня занятые логины во множестве: если очищенный логин уже занят, брось `ValueError` с сообщением `Taken: <логин>`. Для принятой заявки выведи `greeting()`, при ошибке — сообщение исключения.
5. Генератором списка выбери логины администраторов и выведи `Users: <принято>, admins: <из них админов>`.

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

Продаются билеты на концерт: `vip` — проходит ли он в малом VIP-зале, `orders` — заказы по порядку, кортежи `(имя, число билетов)`. Билеты продаются, пока хватает мест.

В заготовке уже есть переменные `vip` и `orders`:

```python
vip = False
orders = [("Ann", 4), ("Bob", 0), ("Cid", 5), ("Dan", 2)]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Hall` с атрибутом класса `seats = 10`; объект хранит число проданных мест (сначала 0). Метод `price(count)` — 500 рублей за билет.
2. Метод `book(name, count)` бросает `ValueError` с сообщением `<имя>: bad count`, если билетов меньше одного, и `<имя>: only <сколько> left`, если мест не хватает (заказ тогда не продаётся целиком). Иначе увеличивает проданные места и возвращает `self.price(count)`.
3. Создай наследника `VipHall` с атрибутом класса `seats = 4` и переопредели `price`: вдвое дороже обычного плюс 300 рублей за заказ (через `super()`).
4. Создай зал нужного класса. Успешные заказы сохраняй в список кортежей `(имя, сумма)`, при ошибке выводи сообщение исключения. Затем выведи для каждого кортежа `<имя> pays <сумма>`.
5. В конце выведи `Sold: <продано>/<мест>, revenue: <выручка>`; выручку посчитай через `sum` по генератору списка.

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

На станции три вида мест: `"pump"` — колонка с бензином, `"premium"` — колонка с премиальным топливом, `"charger"` — зарядка для электромобилей. В `sales` — кортежи `(место, количество)`: литры или киловатт-часы.

В заготовке уже есть переменная `sales`:

```python
sales = [("pump", 40), ("charger", 30), ("premium", 90), ("premium", 20), ("charger", 0)]
```

Не меняй и не удаляй эту строку: при проверке в неё подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Pump` с атрибутом класса `price = 60` и методом `cost(amount)`: для количества меньше 1 или больше 80 он бросает `ValueError` с сообщением `Pump: bad amount <количество>`, иначе возвращает `amount * self.price`.
2. Создай наследника `PremiumPump` с атрибутом класса `price = 75`; его `cost` на 50 рублей меньше родительского (через `super()`).
3. Создай класс `Charger` без наследования, но с методом `cost(amount)`: при количестве меньше 1 — `ValueError` с сообщением `Charger: bad amount <количество>`, иначе `amount * 20 + 100`.
4. Положи по объекту в словарь по названию места и для каждой продажи вызывай `cost` у нужного объекта. Ошибку выводи сообщением исключения; число попыток считай в блоке `finally`, а успешные продажи и выручку — в `try`.
5. Выведи `Served: <успешных> of <попыток>` и `Total: <выручка>`.

#### Пример

Для значений из заготовки программа выводит:

```text
Pump: bad amount 90
Charger: bad amount 0
Served: 3 of 5
Total: 4550
```

После последней строки нужен перевод строки. Пустых строк нет.

#### Подсказка

Коду в цикле неважно, колонка перед ним или зарядка, — он только вызывает `cost`. `self.price` у премиальной колонки найдёт её собственный атрибут класса.

#### Эталонное решение

```python
sales = [("pump", 40), ("charger", 30), ("premium", 90), ("premium", 20), ("charger", 0)]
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
    except ValueError as error:
        print(error)
    finally:
        attempts += 1
print(f"Served: {served} of {attempts}")
print(f"Total: {total}")
```

<a id="py-zach52-race"></a>

### 10. Забег на стадионе

Секундомер записал круги: в `laps` — кортежи `(имя, время)`, время строкой `"минуты:секунды"`. В кортеже `juniors` — имена юниоров. Записи бывают с ошибками: буквы вместо цифр или секунд больше 59.

В заготовке уже есть переменные `juniors` и `laps`:

```python
juniors = ("Kid",)
laps = [("Max", "5:20"), ("Kid", "6:05"), ("Max", "4:58"), ("Kid", "6:x1"), ("Ned", "7:75")]
```

Не меняй и не удаляй эти строки: при проверке в них подставят другие значения, и программа должна выдать правильный ответ и для них.

#### Что нужно сделать

1. Создай класс `Runner`: имя и пустой список времён в секундах. Метод `add(text)` делит строку по двоеточию и переводит части в числа через `int(...)`. Если разобрать строку не удалось (Python сам бросает `ValueError`) или секунд больше 59, метод бросает `ValueError` с сообщением `<имя>: bad time <строка>`; иначе добавляет время в секундах.
2. Добавь свойство `best` через `@property` — наименьшее время бегуна, и метод `category()`, возвращающий `"adult"`.
3. Создай наследника `JuniorRunner`, у которого `category()` возвращает `"junior"`.
4. Храни бегунов в словаре по имени (объект нужного класса создаётся при первой записи бегуна, даже ошибочной). Для каждой записи вызывай `add`, а ошибку поймай `except ValueError` и выведи её сообщение.
5. Генератором словаря собери `{имя: best}` для бегунов с хотя бы одним верным кругом и выведи `<имя> (<категория>): <м>:<сс>` (секунды двумя цифрами), затем `Finished: <с результатом> of <всего бегунов>`.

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
best = {name: runners[name].best for name in runners if runners[name].times}
for name in best:
    print(f"{name} ({runners[name].category()}): {best[name] // 60}:{best[name] % 60:02d}")
print(f"Finished: {len(best)} of {len(runners)}")
```
