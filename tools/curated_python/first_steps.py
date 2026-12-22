"""Проверки шага 1 задач зачёта и пробного зачёта (контрольная точка аттестации, поле `firstStep` задачи банка).

Шаг 1 во всех задачах — объявить первый класс (или интерфейс) с полями, конструктором и простым методом, без проверок
данных и исключений. Проверка смотрит только на классы решения: Java — через reflection, main не запускается; Python —
выполняются только классы и функции, сама программа не запускается. Эталон обязан её проходить, пустая заготовка — нет
(build_attestation.py и Verify.java это проверяют).
"""
from java_oop_checks import checks, exist, private_field, eq, need

# ───────── Java: операторы, как в checks задачи (r.make, r.call, NO, I, S, SI) ─────────
JAVA = {
    "java-zach44-bike-rental": checks(exist("Rental"), private_field("Rental"),
                                      eq('r.call(r.make("Rental", I, 3), "getHours", NO)', 3, "getHours() должен возвращать часы из конструктора")),
    "java-zach44-cinema": need('cls("Ticket") != null && cls("Ticket").isInterface() && Arrays.stream(cls("Ticket").getMethods()).anyMatch(m -> m.getName().equals("price") && m.getParameterCount() == 1)',
                               "Объяви интерфейс Ticket с методом int price(int count)"),
    "java-zach44-bank": checks(exist("Account"), private_field("Account"),
                               eq('r.call(r.make("Account", NO), "getBalance", NO)', 0, "В начале баланс равен 0")),
    "java-zach44-courier": checks(exist("Courier"),
                                  eq('r.call(r.make("Courier", NO), "cost", I, 5)', 200, "Посылка весом 5 кг стоит 200 рублей")),
    "java-zach44-fitness": checks(exist("Member"), private_field("Member"),
                                  eq('r.call(r.make("Member", SI, "Leo", 3), "getName", NO)', '"Leo"', "getName() должен возвращать имя из конструктора")),
    "java-zach44-hotel": need('cls("Room") != null && cls("Room").isInterface() && Arrays.stream(cls("Room").getMethods()).anyMatch(m -> m.getName().equals("nightPrice") && m.getParameterCount() == 0)',
                              "Объяви интерфейс Room с методом int nightPrice()"),
    "java-zach44-store": checks(exist("Product"), private_field("Product"),
                                "{ Object p = r.make(\"Product\", S, \"tea\");\n"
                                + eq('r.call(p, "getName", NO)', '"tea"', "getName() должен возвращать название из конструктора")
                                + eq('r.call(p, "getQty", NO)', 0, "В начале количество равно 0") + "}\n"),
    "java-zach44-tournament": checks(exist("Player"), private_field("Player"),
                                     "{ Object p = r.make(\"Player\", S, \"Ann\");\n"
                                     + eq('r.call(p, "getName", NO)', '"Ann"', "getName() должен возвращать имя из конструктора")
                                     + eq('r.call(p, "getScore", NO)', 0, "В начале сумма очков равна 0") + "}\n"),
    "java-zach44-coffee": need('cls("Drink") != null && cls("Drink").isInterface() && Arrays.stream(cls("Drink").getMethods()).anyMatch(m -> m.getName().equals("price") && m.getParameterCount() == 0)',
                               "Объяви интерфейс Drink с методом int price()"),
    "java-zach44-parking": checks(exist("Vehicle"), private_field("Vehicle"),
                                  "{ Object v = r.make(\"Vehicle\", SI, \"A1\", 2);\n"
                                  + eq('r.call(v, "getPlate", NO)', '"A1"', "getPlate() должен возвращать номер из конструктора")
                                  + eq('r.call(v, "getHours", NO)', 2, "getHours() должен возвращать часы из конструктора") + "}\n"),
    "java-practice44-museum": checks(exist("Visitor"), private_field("Visitor"),
                                     eq('r.call(r.make("Visitor", I, 30), "getAge", NO)', 30, "getAge() должен возвращать возраст из конструктора")),
    "java-practice44-atm": checks(exist("Atm"), private_field("Atm"),
                                  eq('r.call(r.make("Atm", I, 900), "getCash", NO)', 900, "getCash() должен возвращать запас из конструктора")),
}

# ───────── Python: операторы внутри run_checks() (cls(name), need(ok, message)) ─────────
PYTHON = {
    "py-zach52-library": '''loan = cls("Loan")("Dune", 2)
need(loan.title == "Dune" and loan.days_late == 2, "Конструктор Loan должен сохранить название в self.title и дни в self.days_late")''',
    "py-zach52-weather": '''reading = cls("Reading")("Oslo", 5)
need(reading.city == "Oslo" and reading.value == 5, "Конструктор Reading должен сохранить город в self.city и значение в self.value")
need(reading.celsius() == 5, "Метод celsius() должен возвращать self.value")''',
    "py-zach52-shop": '''item = cls("Item")("lamp", 1200, 2)
need(item.name == "lamp" and item.price == 1200 and item.qty == 2, "Конструктор Item должен сохранить название, цену и количество в self.name, self.price и self.qty")''',
    "py-zach52-transport": '''card = cls("Card")("A1")
need(card.number == "A1" and card.balance == 0, "Конструктор Card должен сохранить номер в self.number и задать self.balance = 0")''',
    "py-zach52-olympiad": '''judge = cls("Judge")()
need([judge.grade(s) for s in (90, 85, 75, 55, 10)] == [5, 5, 4, 3, 2], "grade(score) должен ставить 5 от 85 баллов, 4 от 70, 3 от 50 и 2 за меньшее")''',
    "py-zach52-zoo": '''animal = cls("Animal")("Zebra", 300)
need(animal.name == "Zebra" and animal.weight == 300, "Конструктор Animal должен сохранить кличку в self.name и вес в self.weight")''',
    "py-zach52-logins": '''user = cls("User")("  Mike ")
need(user.login == "mike", "Конструктор User должен убрать пробелы по краям, перевести логин в нижний регистр и сохранить в self.login")''',
    "py-zach52-concert": '''hall_class = cls("Hall")
need(getattr(hall_class, "seats", None) == 10, "Запиши в класс Hall атрибут seats = 10")
need(hall_class().sold == 0, "Конструктор Hall должен задать self.sold = 0")''',
    "py-zach52-fuel": '''pump_class = cls("Pump")
need(getattr(pump_class, "price", None) == 60, "Запиши в класс Pump атрибут price = 60")
need(pump_class().cost(40) == 2400, "cost(amount) должен возвращать amount * self.price: 40 литров стоят 2400")''',
    "py-zach52-race": '''runner = cls("Runner")("Max")
need(runner.name == "Max" and runner.times == [], "Конструктор Runner должен сохранить имя в self.name и задать self.times = []")''',
    "py-practice52-trains": '''train = cls("Train")("6001", "08:15", 90)
need(train.number == "6001" and train.minutes == 90, "Конструктор Train должен сохранить номер в self.number и минуты в пути в self.minutes")
need(train.travel() == 90, "Метод travel() должен возвращать self.minutes")''',
    "py-practice52-pantry": '''pantry_class = cls("Pantry")
need(getattr(pantry_class, "unit", None) == "kg", "Запиши в класс Pantry атрибут unit = \\"kg\\"")
need(pantry_class().stock == {}, "Конструктор Pantry должен задать пустой словарь self.stock = {}")''',
}
