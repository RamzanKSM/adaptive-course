"""Аттестация Java K40 (14 декабря): одна задача по темам 1–40, без исключений.

Каждый сюжет требует собственных классов с приватными полями и конструктором, наследования или интерфейса с
переопределением (полиморфизм), подходящей коллекции, цикла и условий; в части сюжетов — static и super. Структуры
решений разные, чтобы соседи не подсказывали друг другу. Не слабее комплекта 1 декабря (тема 32), владелец, 2026-12-13.
"""
from java_tasks import JavaOutputTask

from java_oop_checks import exist, extends, implements, private_field, static_int, declares, eq, checks


def task(slug, title, given, data, hidden, intro, steps, hint, solution, classes, check, wrong, reset=""):
    return JavaOutputTask(
        skill="COLLECTION_SELECTION", difficulty=3, slug=slug, title=title, given=given,
        variants=[data], hidden=hidden, intro=intro, steps=steps, hint=hint,
        solution=solution, classes=classes, constructs=["class", "for"], checks=check, wrong=wrong, reset=reset,
    )


TASKS = []

# ───────── 1. Школьная столовая: наследник с super, Map меню, TreeMap счётчиков ─────────
C1 = '''class Meal {
    private String name;
    private int price;

    Meal(String name, int price) {
        this.name = name;
        this.price = price;
    }

    String getName() { return name; }

    int cost() { return price; }
}

class KidsMeal extends Meal {
    KidsMeal(String name, int price) { super(name, price); }

    @Override
    int cost() { return super.cost() - 30; }
}'''
M1 = '''Map<String, Integer> menu = new HashMap<>();
menu.put("soup", 120);
menu.put("pasta", 180);
menu.put("salad", 90);
Map<String, Integer> counts = new TreeMap<>();
int total = 0;
for (int i = 0; i < dishes.length; i++) {
    if (!menu.containsKey(dishes[i])) {
        System.out.println("No dish: " + dishes[i]);
        continue;
    }
    Meal meal;
    if (kids[i]) meal = new KidsMeal(dishes[i], menu.get(dishes[i]));
    else meal = new Meal(dishes[i], menu.get(dishes[i]));
    System.out.println(meal.getName() + ": " + meal.cost());
    total += meal.cost();
    counts.put(meal.getName(), counts.getOrDefault(meal.getName(), 0) + 1);
}
for (String name : counts.keySet()) System.out.println(name + " x" + counts.get(name));
System.out.println("Total: " + total);'''
TASKS.append(task(
    "java-att40-canteen", "Школьная столовая",
    [("String[]", "dishes"), ("boolean[]", "kids")],
    {"dishes": '{"soup", "pasta", "juice", "soup"}', "kids": "{false, true, false, true}"},
    [{"dishes": "{}", "kids": "{}"}, {"dishes": '{"salad", "salad", "pasta"}', "kids": "{true, false, false}"},
     {"dishes": '{"tea"}', "kids": "{true}"}, {"dishes": '{"pasta", "soup", "salad"}', "kids": "{true, true, true}"}],
    'Помоги кассиру посчитать выручку столовой. Сначала напечатай результат каждого заказа, затем сводку по проданным блюдам и общую сумму.\n\nВ двух массивах одинаковой длины записи с одним индексом относятся к одной порции. `dishes[i]` — название блюда, `kids[i]` равно `true` для детской порции. Например, две порции супа разного размера попадут в одну строку сводки, но цены у них будут разные.',
    [
        'После класса `Solution` объяви класс `Meal` без `public`. В конструкторе `Meal(String name, int price)` сохрани название и обычную цену в приватных полях. Метод `String getName()` возвращает название, а `int cost()` — цену порции.',
        'Создай `KidsMeal` — наследника `Meal`. Передай данные родительскому конструктору. Переопредели `cost()` с `@Override` и вычти 30 рублей из результата `super.cost()`.',
        'В `main` заполни меню `HashMap<String, Integer>`. Обычная порция `soup` стоит 120 рублей, `pasta` — 180, `salad` — 90.',
        'Обработай заказы по порядку. Если блюда нет в меню, выведи `No dish: <название>` и переходи к следующей порции. Такой заказ не влияет на выручку и количество продаж.',
        'Для принятого заказа создай `Meal` или `KidsMeal` в переменной типа `Meal`. Выведи `<название>: <цена порции>`. Прибавь результат `cost()` к выручке и увеличь счётчик блюда в `TreeMap<String, Integer>` на один.',
        'Выведи только проданные блюда по алфавиту в формате `<название> x<количество>`. Последней строкой напечатай `Total: <выручка>`.',
    ],
    "`menu.containsKey(name)` проверяет, есть ли блюдо в меню, а `menu.get(name)` даёт его цену.",
    M1, C1,
    checks(exist("Meal", "KidsMeal"), extends("KidsMeal", "Meal"), private_field("Meal"), declares("KidsMeal", "cost"),
           eq('r.call(r.make("Meal", SI, "soup", 120), "cost", NO)', 120, "Метод cost в Meal возвращает цену"),
           eq('r.call(r.make("KidsMeal", SI, "soup", 120), "cost", NO)', 90, "Детская порция на 30 рублей дешевле")),
    [("детская порция по полной цене", M1, C1.replace("return super.cost() - 30;", "return super.cost();")),
     ("блюда в порядке заказа", M1.replace("new TreeMap<>()", "new LinkedHashMap<>()")),
     ("неизвестное блюдо пропущено молча", M1.replace('        System.out.println("No dish: " + dishes[i]);\n', ""))],
))

# ───────── 2. Такси: интерфейс тарифа, композиция Ride, ArrayList цен ─────────
C2 = '''interface Tariff {
    int price(int km);
}

class Economy implements Tariff {
    public int price(int km) { return 50 + km * 15; }
}

class Comfort implements Tariff {
    public int price(int km) {
        int sum = 90 + km * 25;
        if (sum < 200) return 200;
        return sum;
    }
}

class Ride {
    private Tariff tariff;
    private int km;

    Ride(Tariff tariff, int km) {
        this.tariff = tariff;
        this.km = km;
    }

    int price() { return tariff.price(km); }
}'''
M2 = '''List<Integer> prices = new ArrayList<>();
for (int i = 0; i < tariffs.length; i++) {
    Tariff tariff;
    if (tariffs[i].equals("comfort")) tariff = new Comfort();
    else tariff = new Economy();
    Ride ride = new Ride(tariff, kms[i]);
    prices.add(ride.price());
    System.out.println("Ride " + (i + 1) + ": " + ride.price());
}
if (prices.isEmpty()) System.out.println("No rides");
else {
    int max = prices.get(0), sum = 0;
    for (int price : prices) {
        sum += price;
        if (price > max) max = price;
    }
    System.out.println("Max: " + max);
    System.out.println("Average: " + sum / prices.size());
}'''
TASKS.append(task(
    "java-att40-taxi", "Вызовы такси",
    [("String[]", "tariffs"), ("int[]", "kms")],
    {"tariffs": '{"economy", "comfort", "comfort", "economy"}', "kms": "{4, 2, 10, 0}"},
    [{"tariffs": "{}", "kms": "{}"}, {"tariffs": '{"comfort"}', "kms": "{5}"},
     {"tariffs": '{"economy", "economy"}', "kms": "{1, 2}"}, {"tariffs": '{"comfort", "comfort", "economy"}', "kms": "{0, 4, 30}"}],
    'Диспетчеру нужен отчёт за смену. Рассчитай стоимость каждой поездки, затем найди самую дорогую поездку и среднюю цену по всем поездкам.\n\nМассивы одинаковой длины. Для поездки с индексом `i` тариф записан в `tariffs[i]`, а расстояние в целых километрах — в `kms[i]`. Тариф `"comfort"` означает комфорт, любое другое значение — эконом.',
    [
        'После `Solution` объяви интерфейс `Tariff` с методом `int price(int km)`. Он должен возвращать полную стоимость одной поездки в рублях.',
        'Реализуй `Tariff` в двух классах. В `Economy` к 50 рублям за подачу прибавь 15 рублей за каждый километр. В `Comfort` к 90 рублям прибавь 25 за километр. Если для комфорта получилось меньше 200, возьми 200 рублей. Например, 2 км в комфортном такси стоят 200 рублей, хотя по формуле получается 140.',
        'Создай класс `Ride`. Конструктор `Ride(Tariff tariff, int km)` сохраняет тариф и расстояние в приватных полях. В методе `int price()` вызови метод тарифа, передав ему расстояние этой поездки.',
        'В `main` для каждой записи создай `Ride` с подходящим тарифом. Сохрани цену в `ArrayList<Integer>` и выведи `Ride <номер>: <цена>`. Нумеруй поездки с 1 в исходном порядке.',
        'После всех поездок выведи на отдельных строках `Max: <максимальная цена>` и `Average: <средняя цена>`. Для среднего раздели общую стоимость на число поездок и отбрось дробную часть.',
        'Если оба массива пусты, выведи только `No rides`.',
    ],
    "Поле типа интерфейса может хранить объект любого класса, который его реализует, — `Ride` не знает, какой тариф внутри.",
    M2, C2,
    checks(exist("Tariff", "Economy", "Comfort", "Ride"), implements("Economy", "Tariff"), implements("Comfort", "Tariff"), private_field("Ride"),
           eq('r.call(r.make("Economy", NO), "price", I, 4)', 110, "Проверь тариф эконом"),
           eq('r.call(r.make("Comfort", NO), "price", I, 2)', 200, "Комфорт стоит не меньше 200 рублей"),
           eq('r.call(r.make("Comfort", NO), "price", I, 10)', 340, "Проверь тариф комфорт")),
    [("нет минимальной цены комфорта", M2, C2.replace("        if (sum < 200) return 200;\n", "")),
     ("среднее по всем тарифам как эконом", M2.replace('if (tariffs[i].equals("comfort")) tariff = new Comfort();\n    else ', "")),
     ("номера поездок с нуля", M2.replace('"Ride " + (i + 1)', '"Ride " + i'))],
))

# ───────── 3. Питомник растений: static-счётчик, HashSet видов, наследник ─────────
C3 = '''class Plant {
    static int count = 0;
    private String species;
    private int height;

    Plant(String species, int height) {
        this.species = species;
        this.height = height;
        count++;
    }

    String getSpecies() { return species; }

    int getHeight() { return height; }

    int water() { return height / 10 + 1; }
}

class Cactus extends Plant {
    Cactus(String species, int height) { super(species, height); }

    @Override
    int water() { return 1; }
}'''
M3 = '''List<Plant> plants = new ArrayList<>();
Set<String> kinds = new HashSet<>();
for (int i = 0; i < species.length; i++) {
    if (types[i].equals("cactus")) plants.add(new Cactus(species[i], heights[i]));
    else plants.add(new Plant(species[i], heights[i]));
    kinds.add(species[i]);
}
int total = 0;
for (Plant plant : plants) {
    System.out.println(plant.getSpecies() + " " + plant.getHeight() + " cm: " + plant.water() + " L");
    total += plant.water();
}
System.out.println("Water: " + total + " L");
System.out.println("Species: " + kinds.size());
System.out.println("Plants: " + Plant.count);'''
TASKS.append(task(
    "java-att40-nursery", "Питомник растений",
    [("String[]", "species"), ("String[]", "types"), ("int[]", "heights")],
    {"species": '{"fern", "aloe", "fern", "opuntia"}', "types": '{"plant", "cactus", "plant", "cactus"}', "heights": "{35, 120, 9, 40}"},
    [{"species": "{}", "types": "{}", "heights": "{}"},
     {"species": '{"ivy", "ivy", "ivy"}', "types": '{"plant", "plant", "plant"}', "heights": "{10, 0, 99}"},
     {"species": '{"agave"}', "types": '{"cactus"}', "heights": "{300}"},
     {"species": '{"mint", "sage"}', "types": '{"plant", "cactus"}', "heights": "{19, 20}"}],
    'Питомнику нужно узнать, сколько воды потребуется на неделю. Рассчитай расход каждого растения и общий объём воды. Отдельно посчитай, сколько в питомнике растений и сколько разных видов.\n\nТри массива одинаковой длины описывают одни и те же растения. Для индекса `i` вид указан в `species[i]`, тип — в `types[i]`, высота в сантиметрах — в `heights[i]`. Если два растения одного вида, поливать нужно каждое.',
    [
        'После `Solution` объяви класс `Plant` без `public`. Сохрани вид и высоту в приватных полях. Добавь методы `String getSpecies()` и `int getHeight()`.',
        'Добавь общее для всех растений поле `static int count`. Конструктор `Plant(String species, int height)` должен сохранить данные и увеличить счётчик на один. Каждый кактус тоже учитывается ровно один раз.',
        'В `Plant` реализуй `int water()`. Раздели высоту на 10 нацело и прибавь 1. Например, растению высотой 35 см нужно 4 литра в неделю.',
        'В наследнике `Cactus` вызови родительский конструктор и переопредели `water()` с `@Override`. Любому кактусу нужен 1 литр независимо от высоты.',
        'В `main` для типа `"cactus"` создай `Cactus`, для остальных — `Plant`. Помести объекты в `ArrayList<Plant>` в исходном порядке, а названия видов — в `HashSet<String>`.',
        'Для каждого растения выведи `<вид> <высота> cm: <литры> L`. Сложи результаты `water()` и напечатай три итоговые строки по порядку — `Water: <сумма> L`, `Species: <число разных видов>`, `Plants: <значение Plant.count>`.',
    ],
    "Множество хранит каждое значение один раз, поэтому его размер — число разных видов. Статическое поле одно на весь класс.",
    M3, C3,
    checks(exist("Plant", "Cactus"), extends("Cactus", "Plant"), private_field("Plant"), static_int("Plant", "count"), declares("Cactus", "water"),
           eq('r.call(r.make("Plant", SI, "fern", 35), "water", NO)', 4, "Проверь полив обычного растения"),
           eq('r.call(r.make("Plant", SI, "fern", 9), "water", NO)', 1, "Растению ниже 10 см нужен 1 литр"),
           eq('r.call(r.make("Cactus", SI, "aloe", 120), "water", NO)', 1, "Кактусу всегда нужен 1 литр")),
    [("кактус поливается как обычное растение", M3, C3.replace('''    @Override
    int water() { return 1; }''', "")),
     ("виды считаются с повторами", M3.replace("Set<String> kinds = new HashSet<>();", "List<String> kinds = new ArrayList<>();")),
     ("полив без добавочного литра", M3, C3.replace("return height / 10 + 1;", "return height / 10;"))],
    reset='setStatic("Plant", "count", 0);',
))

# ───────── 4. Багаж в аэропорту: наследник с super, TreeMap по рейсам ─────────
C4 = '''class Bag {
    private String flight;
    private int weight;

    Bag(String flight, int weight) {
        this.flight = flight;
        this.weight = weight;
    }

    String getFlight() { return flight; }

    int getWeight() { return weight; }

    int fee() {
        if (weight <= 20) return 0;
        return (weight - 20) * 100;
    }
}

class FragileBag extends Bag {
    FragileBag(String flight, int weight) { super(flight, weight); }

    @Override
    int fee() { return super.fee() + 300; }
}'''
M4 = '''Map<String, Integer> fees = new TreeMap<>();
int heavy = 0;
for (int i = 0; i < flights.length; i++) {
    Bag bag;
    if (fragile[i]) bag = new FragileBag(flights[i], weights[i]);
    else bag = new Bag(flights[i], weights[i]);
    fees.put(bag.getFlight(), fees.getOrDefault(bag.getFlight(), 0) + bag.fee());
    if (bag.getWeight() > 20) heavy++;
}
for (String flight : fees.keySet()) System.out.println(flight + ": " + fees.get(flight));
System.out.println("Heavy bags: " + heavy);'''
TASKS.append(task(
    "java-att40-airport", "Багаж в аэропорту",
    [("String[]", "flights"), ("int[]", "weights"), ("boolean[]", "fragile")],
    {"flights": '{"SU12", "AF7", "SU12", "AF7", "LH3"}', "weights": "{23, 18, 20, 30, 5}", "fragile": "{false, true, false, false, true}"},
    [{"flights": "{}", "weights": "{}", "fragile": "{}"}, {"flights": '{"BA1", "BA1"}', "weights": "{21, 20}", "fragile": "{false, false}"},
     {"flights": '{"ZZ9"}', "weights": "{40}", "fragile": "{true}"},
     {"flights": '{"QR5", "EK2", "QR5"}', "weights": "{0, 25, 19}", "fragile": "{true, false, true}"}],
    'Стойка регистрации должна сообщить, сколько рублей доплатили за багаж на каждом рейсе и сколько всего чемоданов весили больше 20 кг. Доплату рассчитывают отдельно для каждого чемодана.\n\nВ массивах одинаковой длины `flights[i]` — номер рейса, `weights[i]` — вес чемодана в килограммах, `fragile[i]` равно `true` для хрупкого багажа. На одном рейсе может быть несколько чемоданов.',
    [
        'После `Solution` объяви класс `Bag` без `public`. Конструктор `Bag(String flight, int weight)` сохраняет рейс и вес в приватных полях. Добавь методы `String getFlight()` и `int getWeight()`.',
        'В методе `int fee()` верни 0 для веса до 20 кг включительно. За каждый килограмм сверх 20 начисли 100 рублей. Например, обычный чемодан весом 23 кг обойдётся в 300 рублей.',
        'Создай наследника `FragileBag` и вызови родительский конструктор. Переопредели `fee()` с `@Override`. Прибавь к `super.fee()` 300 рублей за упаковку. Эту сумму берут и за лёгкий хрупкий багаж.',
        'В `main` для каждой записи создай `Bag` или `FragileBag` в переменной типа `Bag`. Прибавь результат `fee()` к сумме рейса в `TreeMap<String, Integer>`. Включи в отчёт и рейсы с нулевой суммой.',
        'В отдельном счётчике учитывай только чемоданы тяжелее 20 кг. Сама по себе плата за упаковку не делает чемодан тяжёлым.',
        'Выведи по одной строке `<рейс>: <сумма доплат>` на рейс в алфавитном порядке номеров. Затем выведи `Heavy bags: <число тяжёлых чемоданов>`.',
    ],
    "TreeMap держит ключи по возрастанию — по алфавиту для строк. `getOrDefault(key, 0)` даёт 0 для нового рейса.",
    M4, C4,
    checks(exist("Bag", "FragileBag"), extends("FragileBag", "Bag"), private_field("Bag"), declares("FragileBag", "fee"),
           eq('r.call(r.make("Bag", SI, "X1", 20), "fee", NO)', 0, "До 20 кг включительно багаж бесплатный"),
           eq('r.call(r.make("Bag", SI, "X1", 23), "fee", NO)', 300, "Проверь доплату за лишний вес"),
           eq('r.call(r.make("FragileBag", SI, "X1", 18), "fee", NO)', 300, "Хрупкий багаж дороже на 300 рублей")),
    [("бесплатно до 21 кг", M4, C4.replace("if (weight <= 20) return 0;", "if (weight <= 21) return 0;")),
     ("рейсы в порядке регистрации", M4.replace("new TreeMap<>()", "new LinkedHashMap<>()")),
     ("хрупкий багаж без доплаты за вес", M4, C4.replace("return super.fee() + 300;", "return 300;"))],
))

# ───────── 5. Онлайн-курсы: наследник, LinkedHashMap списков по студенту ─────────
C5 = '''class Course {
    private String title;
    private int lessons;

    Course(String title, int lessons) {
        this.title = title;
        this.lessons = lessons;
    }

    String getTitle() { return title; }

    int getLessons() { return lessons; }

    int price() { return lessons * 200; }
}

class PremiumCourse extends Course {
    PremiumCourse(String title, int lessons) { super(title, lessons); }

    @Override
    int price() { return super.price() + getLessons() * 100; }
}'''
M5 = '''Map<String, List<Course>> bought = new LinkedHashMap<>();
for (int i = 0; i < students.length; i++) {
    Course course;
    if (premium[i]) course = new PremiumCourse(titles[i], lessons[i]);
    else course = new Course(titles[i], lessons[i]);
    if (!bought.containsKey(students[i])) bought.put(students[i], new ArrayList<>());
    bought.get(students[i]).add(course);
}
for (String student : bought.keySet()) {
    int sum = 0;
    String names = "";
    for (Course course : bought.get(student)) {
        sum += course.price();
        if (!names.isEmpty()) names += ", ";
        names += course.getTitle();
    }
    System.out.println(student + ": " + names + " = " + sum);
}
System.out.println("Students: " + bought.size());'''
TASKS.append(task(
    "java-att40-courses", "Онлайн-курсы",
    [("String[]", "students"), ("String[]", "titles"), ("int[]", "lessons"), ("boolean[]", "premium")],
    {"students": '{"Ira", "Tom", "Ira"}', "titles": '{"Java", "Design", "SQL"}', "lessons": "{10, 4, 6}", "premium": "{false, true, true}"},
    [{"students": "{}", "titles": "{}", "lessons": "{}", "premium": "{}"},
     {"students": '{"Zoe", "Abe", "Zoe"}', "titles": '{"Art", "Go", "Web"}', "lessons": "{1, 2, 3}", "premium": "{true, false, false}"},
     {"students": '{"Kim"}', "titles": '{"Math"}', "lessons": "{0}", "premium": "{false}"},
     {"students": '{"Lea", "Lea", "Lea"}', "titles": '{"A", "B", "C"}', "lessons": "{2, 2, 2}", "premium": "{false, true, false}"}],
    'Школа хочет получить по одной строке на каждого покупателя. В ней должны быть все купленные им курсы в порядке покупки и общая сумма к оплате.\n\nЧетыре массива одинаковой длины описывают покупки. Для записи `i` известны имя `students[i]`, название курса `titles[i]`, число уроков `lessons[i]` и признак проверки домашних заданий `premium[i]`. Покупки одного человека могут идти с перерывами.',
    [
        'После `Solution` объяви класс `Course` без `public`. Конструктор `Course(String title, int lessons)` сохраняет название и число уроков в приватных полях. Добавь методы `String getTitle()` и `int getLessons()`.',
        'Реализуй `int price()` в `Course`. Обычная стоимость всего курса равна числу уроков, умноженному на 200 рублей.',
        'Создай наследника `PremiumCourse` с вызовом родительского конструктора. Переопредели `price()` с `@Override`. К результату `super.price()` прибавь 100 рублей за каждый урок. Например, курс из трёх уроков с проверкой стоит 900 рублей.',
        'В `main` создай `LinkedHashMap<String, List<Course>>`. При первой покупке студента заведи для него пустой список. При каждой покупке добавляй в его список новый `PremiumCourse`, если `premium[i]` равно `true`, иначе `Course`.',
        'Обойди студентов в порядке их первого появления. Для каждого отдельно сложи цены и собери названия через запятую с пробелом. Выведи `<имя>: <название 1>, <название 2> = <сумма>`. Если курс один, запятая не нужна.',
        'В конце выведи `Students: <число разных студентов>`.',
    ],
    "Значением словаря может быть список: `bought.get(name).add(course)` добавляет курс в список этого студента.",
    M5, C5,
    checks(exist("Course", "PremiumCourse"), extends("PremiumCourse", "Course"), private_field("Course"), declares("PremiumCourse", "price"),
           eq('r.call(r.make("Course", SI, "Java", 10), "price", NO)', 2000, "Проверь цену обычного курса"),
           eq('r.call(r.make("PremiumCourse", SI, "SQL", 6), "price", NO)', 1800, "Проверь цену курса с проверкой заданий")),
    [("премиум без базовой цены", M5, C5.replace("return super.price() + getLessons() * 100;", "return getLessons() * 100;")),
     ("студенты по алфавиту", M5.replace("new LinkedHashMap<>()", "new TreeMap<>()")),
     ("курсы без разделителя", M5.replace('        if (!names.isEmpty()) names += ", ";\n', ""))],
))

# ───────── 6. Автомойка: static-номер талона, HashSet очереди, наследник ─────────
C6 = '''class Wash {
    static int lastNumber = 0;
    private int number;
    private String plate;

    Wash(String plate) {
        this.plate = plate;
        lastNumber++;
        number = lastNumber;
    }

    int getNumber() { return number; }

    String getPlate() { return plate; }

    int minutes() { return 15; }

    int price() { return 500; }
}

class FullWash extends Wash {
    FullWash(String plate) { super(plate); }

    @Override
    int minutes() { return 40; }

    @Override
    int price() { return 1200; }
}'''
M6 = '''Set<String> waiting = new HashSet<>();
List<Wash> queue = new ArrayList<>();
for (int i = 0; i < plates.length; i++) {
    if (waiting.contains(plates[i])) {
        System.out.println("Already in queue: " + plates[i]);
        continue;
    }
    waiting.add(plates[i]);
    if (programs[i].equals("full")) queue.add(new FullWash(plates[i]));
    else queue.add(new Wash(plates[i]));
}
int minutes = 0, money = 0;
for (Wash wash : queue) {
    minutes += wash.minutes();
    money += wash.price();
    System.out.println("#" + wash.getNumber() + " " + wash.getPlate() + " ready in " + minutes + " min");
}
System.out.println("Cars: " + queue.size() + ", money: " + money);'''
TASKS.append(task(
    "java-att40-carwash", "Очередь на автомойке",
    [("String[]", "plates"), ("String[]", "programs")],
    {"plates": '{"A111", "B222", "A111", "C333"}', "programs": '{"full", "basic", "basic", "full"}'},
    [{"plates": "{}", "programs": "{}"}, {"plates": '{"K1", "K1", "K1"}', "programs": '{"basic", "full", "full"}'},
     {"plates": '{"M5", "N6", "O7"}', "programs": '{"basic", "basic", "basic"}'}, {"plates": '{"P8", "R9"}', "programs": '{"full", "turbo"}'}],
    'На автомойке один пост. Машины моют по очереди без перерывов. Для каждой принятой машины сообщи, через сколько минут от начала работы она будет готова, затем подсчитай выручку.\n\nВ массивах одинаковой длины `plates[i]` — номер машины, `programs[i]` — выбранная программа. Сначала принимают все заявки, затем начинают мойку. Если номер повторился, действует только первая запись, даже если водитель выбрал другую программу.',
    [
        'После `Solution` объяви класс `Wash` без `public`. Добавь `static int lastNumber` и приватные поля для номера талона и номера машины. Конструктор `Wash(String plate)` увеличивает `lastNumber` на 1 и присваивает получившийся номер талону. Первый талон — 1. Добавь `int getNumber()` и `String getPlate()`.',
        'В `Wash` методы `int minutes()` и `int price()` возвращают 15 минут и 500 рублей. В наследнике `FullWash` вызови родительский конструктор и переопредели оба метода с `@Override` для 40 минут и 1200 рублей.',
        'В `main` проверяй номера через `HashSet<String>` до создания объекта. Для повтора сразу выведи `Already in queue: <номер машины>` и пропусти заявку. Талон для неё не выдаётся.',
        'Для программы `"full"` создай `FullWash`, для любой другой — `Wash`. Храни принятые заявки в `ArrayList<Wash>` в порядке поступления.',
        'Когда все заявки разобраны, пройди по очереди. Прибавляй длительность очередной мойки к уже прошедшему времени. Выведи `#<талон> <номер машины> ready in <минуты> min`. Например, после полной мойки и обычной вторая машина готова через 40 + 15 = 55 минут.',
        'Сложи цены принятых заявок и выведи `Cars: <число машин>, money: <выручка>`.',
    ],
    "Время готовности машины — сумма длительностей всех машин до неё и её самой. Статическое поле общее для всех объектов, а поле номера талона у каждого своё.",
    M6, C6,
    checks(exist("Wash", "FullWash"), extends("FullWash", "Wash"), private_field("Wash"), static_int("Wash", "lastNumber"),
           declares("FullWash", "minutes"), declares("FullWash", "price"),
           eq('r.call(r.make("Wash", S, "X"), "price", NO)', 500, "Обычная мойка стоит 500"),
           eq('r.call(r.make("FullWash", S, "X"), "minutes", NO)', 40, "Полная мойка длится 40 минут"),
           eq('r.call(r.make("FullWash", S, "X"), "price", NO)', 1200, "Полная мойка стоит 1200")),
    [("повторная запись принимается", M6.replace('    if (waiting.contains(plates[i])) {\n        System.out.println("Already in queue: " + plates[i]);\n        continue;\n    }\n', "")),
     ("время только своей мойки", M6.replace('" ready in " + minutes + " min"', '" ready in " + wash.minutes() + " min"')),
     ("полная мойка по времени обычной", M6, C6.replace('''    @Override
    int minutes() { return 40; }

''', ""))],
    reset='setStatic("Wash", "lastNumber", 0);',
))
