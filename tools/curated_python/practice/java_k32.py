"""Пробная аттестация Java K32: переопределение методов."""
from java_tasks import JavaOutputTask


def checks(parent, child, method, parent_answers, child_answers):
    a = ', '.join(map(str, parent_answers))
    b = ', '.join(map(str, child_answers))
    return f'''Class<?> p = cls("{parent}"), c = cls("{child}");
need(p != null && c != null, "Создай классы {parent} и {child} после Solution");
need(c.getSuperclass() == p, "Сделай {child} наследником {parent}");
try {{
    Method pm = p.getDeclaredMethod("{method}", int.class);
    Method cm = c.getDeclaredMethod("{method}", int.class);
    need(pm.getReturnType() == int.class && cm.getReturnType() == int.class &&
         !Modifier.isStatic(pm.getModifiers()) && !Modifier.isStatic(cm.getModifiers()) &&
         !Modifier.isPrivate(pm.getModifiers()) && !Modifier.isPrivate(cm.getModifiers()),
         "Оба метода должны возвращать int и быть доступными методами объектов");
    pm.setAccessible(true); cm.setAccessible(true);
    Object po = p.getDeclaredConstructor().newInstance(), co = c.getDeclaredConstructor().newInstance();
    int[] inputs = {{0, 1, 7, 100}};
    int[] pa = {{{a}}}, ca = {{{b}}};
    for (int i = 0; i < inputs.length; i++) {{
        need(((Integer) pm.invoke(po, inputs[i])) == pa[i], "Проверь метод {method} в {parent}");
        need(((Integer) cm.invoke(co, inputs[i])) == ca[i], "Проверь метод {method} в {child}");
    }}
}} catch (ReflectiveOperationException e) {{ need(false, "Опиши классы и методы по условию"); }}'''


POSTERS = '''class Poster {
    int ink(int size) { return size * 2 + 4; }
}
class ColorPoster extends Poster {
    @Override
    int ink(int size) { return size * 3 + 1; }
}'''
POSTERS_MAIN = '''Poster plain = new Poster();
ColorPoster color = new ColorPoster();
int first = -1;
for (int i = 0; i < sizes.length; i++) {
    if (plain.ink(sizes[i]) == color.ink(sizes[i]) && first == -1) first = i;
}
if (first == -1) System.out.println("No match");
else System.out.println("First match: " + first);'''

TASKS = [JavaOutputTask(
    skill="METHOD_OVERRIDE", difficulty=3, slug="java-practice32-posters", title="Расход краски на афиши",
    given=[("int[]", "sizes")], variants=[{"sizes": "{1, 3, 5, 3}"}],
    hidden=[{"sizes": "{}"}, {"sizes": "{0, 1, 2}"}, {"sizes": "{3, 3}"}, {"sizes": "{4, 3}"}],
    intro="Типография сравнивает расход краски на обычные и цветные афиши. В массиве `sizes` указаны неотрицательные размеры афиш в порядке поступления.",
    steps=["После класса `Solution` создай класс `Poster` без `public` с обычным методом `int ink(int size)`: он возвращает расход `size * 2 + 4`.",
           "Создай наследника `ColorPoster` и переопредели в нём `int ink(int size)` с `@Override`: расход равен `size * 3 + 1`.",
           "В `main` создай по одному объекту обоих классов. Перебери размеры по порядку и вызови оба метода для каждого размера. Найди индекс первой афиши, у которой расходы равны; индексация начинается с нуля.",
           "Если такая афиша есть, выведи `First match: ` и её индекс. Иначе, в том числе для пустого массива, выведи `No match`."],
    hint="Храни индекс найденной афиши; исходное значение -1 удобно обозначает, что совпадения ещё нет.",
    solution=POSTERS_MAIN, classes=POSTERS, constructs=["class", "for", "if"],
    checks=checks("Poster", "ColorPoster", "ink", [4, 6, 18, 204], [1, 4, 22, 301]),
    wrong=[("обычный расход без постоянной части", POSTERS_MAIN, POSTERS.replace("size * 2 + 4", "size * 2")),
           ("цветной расход без постоянной части", POSTERS_MAIN, POSTERS.replace("size * 3 + 1", "size * 3")),
           ("выбирает последнее совпадение", POSTERS_MAIN.replace(" && first == -1", ""))],
)]

RACE = '''class Track {
    int score(int seconds) { return 100 - seconds; }
}
class BonusTrack extends Track {
    @Override
    int score(int seconds) { return 110 - seconds * 2; }
}'''
RACE_MAIN = '''Track normal = new Track();
BonusTrack bonus = new BonusTrack();
int best = 0;
int current = 0;
for (int seconds : times) {
    if (bonus.score(seconds) > normal.score(seconds)) {
        current++;
        if (current > best) best = current;
    } else current = 0;
}
System.out.println("Longest streak: " + best);'''
TASKS.append(JavaOutputTask(
    skill="METHOD_OVERRIDE", difficulty=3, slug="java-practice32-race", title="Серия заездов",
    given=[("int[]", "times")], variants=[{"times": "{4, 5, 12, 3, 9, 1}"}],
    hidden=[{"times": "{}"}, {"times": "{10, 11}"}, {"times": "{1, 2, 3}"}, {"times": "{9, 10, 9, 9}"}],
    intro="В массиве `times` записано время заездов в секундах, от 0 до 100 включительно. Нужно сравнить баллы на обычной и бонусной трассе.",
    steps=["После `Solution` создай класс `Track` без `public` с обычным методом `int score(int seconds)`, возвращающим `100 - seconds`.",
           "Создай наследника `BonusTrack` и переопредели `int score(int seconds)` с `@Override`: он возвращает `110 - seconds * 2`. Баллы могут быть отрицательными.",
           "В `main` создай объекты обоих классов. Для каждого времени по порядку вызови оба метода. Найди длину самой длинной непрерывной серии заездов, где балл бонусной трассы строго больше обычного; равенство прерывает серию.",
           "Выведи `Longest streak: ` и длину серии. Для пустого массива или отсутствия таких заездов выведи 0."],
    hint="Храни текущую длину серии и наибольшую найденную; когда условие нарушается, обнуляй текущую длину.",
    solution=RACE_MAIN, classes=RACE, constructs=["class", "for", "if"],
    checks=checks("Track", "BonusTrack", "score", [100, 99, 93, 0], [110, 108, 96, -90]),
    wrong=[("обычная трасса начисляет лишний балл", RACE_MAIN, RACE.replace("100 - seconds", "101 - seconds")),
           ("неверный расчёт бонусной трассы", RACE_MAIN, RACE.replace("110 - seconds * 2", "110 - seconds")),
           ("равенство не прерывает серию", RACE_MAIN.replace(" > normal.score", " >= normal.score")),
           ("считает все подходящие заезды вместо серии", RACE_MAIN.replace("} else current = 0;", "}"))],
))
