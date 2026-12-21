"""Проверки задач с собственными классами Java через reflection (аттестация, зачёт, пробные задачи)."""

# Вспомогательный локальный класс для проверок через reflection (Java 15: у локального класса нет static-методов).
PRE = '''class R {
    Object make(String c, Class<?>[] t, Object... a) throws Exception { Constructor<?> k = cls(c).getDeclaredConstructor(t); k.setAccessible(true); return k.newInstance(a); }
    Method find(Class<?> k, String n, Class<?>[] t) { for (Class<?> q = k; q != null; q = q.getSuperclass()) { try { Method m = q.getDeclaredMethod(n, t); m.setAccessible(true); return m; } catch (NoSuchMethodException e) { } } return null; }
    Object call(Object o, String n, Class<?>[] t, Object... a) throws Exception { Method m = find(o.getClass(), n, t); if (m == null) throw new NoSuchMethodException(n); return m.invoke(o, a); }
    Object stat(String c, String n, Class<?>[] t, Object... a) throws Exception { Method m = cls(c).getDeclaredMethod(n, t); m.setAccessible(true); return m.invoke(null, a); }
    boolean fails(Class<?> ex, java.util.concurrent.Callable<Object> f) throws Exception { try { f.call(); return false; } catch (InvocationTargetException e) { return ex.isInstance(e.getCause()); } }
}
R r = new R();
Class<?>[] NO = {};
Class<?>[] I = {int.class};
Class<?>[] S = {String.class};
Class<?>[] SI = {String.class, int.class};
'''


def need(cond, msg):
    return f'need({cond}, "{msg}");\n'


def exist(*names):
    cond = " && ".join(f'cls("{n}") != null' for n in names)
    return need(cond, "Создай после Solution: " + ", ".join(names))


def extends(child, parent):
    return need(f'cls("{child}").getSuperclass() == cls("{parent}")', f"Класс {child} должен наследовать {parent}")


def implements(cls_name, iface):
    return (need(f'cls("{iface}").isInterface()', f"{iface} должен быть интерфейсом")
            + need(f'Arrays.asList(cls("{cls_name}").getInterfaces()).contains(cls("{iface}"))', f"Класс {cls_name} должен реализовать интерфейс {iface}"))


def private_field(c):
    return need(f'Arrays.stream(cls("{c}").getDeclaredFields()).anyMatch(f -> Modifier.isPrivate(f.getModifiers()) && !Modifier.isStatic(f.getModifiers()))',
                f"Храни данные объекта {c} в приватных полях")


def static_int(c, name):
    return need(f'Arrays.stream(cls("{c}").getDeclaredFields()).anyMatch(f -> f.getName().equals("{name}") && f.getType() == int.class && Modifier.isStatic(f.getModifiers()))',
                f"Объяви в классе {c} статическое поле int {name}")


def declares(c, method, types="NO"):
    return need(f'Arrays.stream(cls("{c}").getDeclaredMethods()).anyMatch(m -> m.getName().equals("{method}"))',
                f"Переопредели метод {method} в классе {c}")


def throws_decl(owner, method, types):
    return need(f'Arrays.asList(cls("{owner}").getDeclaredMethod("{method}", {types}).getExceptionTypes()).contains(Exception.class)',
                f"Метод {method} должен объявлять throws Exception")


def eq(expr, expected, msg):
    return need(f"Objects.equals({expr}, {expected})", msg)


def fails(exc, expr, msg):
    return need(f"r.fails({exc}.class, () -> {expr})", msg)


def checks(*parts):
    return ("try {\n" + PRE + "".join(parts)
            + '} catch (ReflectiveOperationException e) { need(false, "Опиши классы, конструкторы и методы с сигнатурами из условия"); }')


def own_checked(name):
    """Своё проверяемое исключение: class <name> extends Exception (не RuntimeException)."""
    return need(f'cls("{name}") != null && Exception.class.isAssignableFrom(cls("{name}")) && !RuntimeException.class.isAssignableFrom(cls("{name}"))',
                f"Создай после Solution своё проверяемое исключение: class {name} extends Exception")


def throws_own(owner, method, types, exc):
    return need(f'Arrays.asList(cls("{owner}").getDeclaredMethod("{method}", {types}).getExceptionTypes()).contains(cls("{exc}"))',
                f"Метод {method} должен объявлять throws {exc}")


def fails_own(exc, expr, msg):
    return need(f'r.fails(cls("{exc}"), () -> {expr})', msg)


def exc_class(name):
    """Исходный код своего исключения с конструктором от сообщения."""
    return f"class {name} extends Exception {{\n    {name}(String message) {{ super(message); }}\n}}"
