package org.example.container;

import org.example.exceptions.*;
import org.reflections.Reflections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.example.annotations.Autowired;
import org.example.annotations.Component;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * IoC-контейнер, управляющий бинами, помеченными аннотацией {@link Component}.
 * Поддерживает внедрение зависимостей через поля и конструкторы (аннотация {@link Autowired}).
 * Бины создаются лениво – при первом запросе через {@link #getBean}.
 */
public class AnnotationContainer {

    private static final Logger logger = LoggerFactory.getLogger(AnnotationContainer.class);

    // Хранилище определений бинов (имя -> класс)
    private final Map<String, BeanDefinition> beanDefinitions = new ConcurrentHashMap<>();

    // Хранилище созданных экземпляров (singleton)
    private final Map<String, Object> beanInstances = new ConcurrentHashMap<>();

    /**
     * Сканирует указанный пакет и все подпакеты, регистрируя все классы, помеченные {@link Component}.
     *
     * @param packageName имя пакета для сканирования
     * @throws IllegalArgumentException если бин с таким именем уже зарегистрирован
     */
    public void scan(String packageName) {
        logger.info("Scanning package: {}", packageName);
        Reflections reflections = new Reflections(packageName);
        Set<Class<?>> componentClasses = reflections.getTypesAnnotatedWith(Component.class);

        for (Class<?> clazz : componentClasses) {
            Component component = clazz.getAnnotation(Component.class);
            String beanName = component.value().trim().isEmpty()
                    ? decapitalize(clazz.getSimpleName())
                    : component.value();

            if (beanDefinitions.containsKey(beanName)) {
                String msg = "Bean with name '" + beanName + "' already registered";
                logger.error(msg);
                throw new IllegalArgumentException(msg);
            }

            beanDefinitions.put(beanName, new BeanDefinition(beanName, clazz));
            logger.debug("Registered bean: name='{}', class={}", beanName, clazz.getName());
        }
        logger.info("Scan completed. Registered {} beans", beanDefinitions.size());
    }

    /**
     * Регистрирует класс, помеченный {@link Component}. Имя бина формируется из названия класса с маленькой буквы.
     *
     * @param beanClass класс, помеченный {@link Component}
     * @throws IllegalArgumentException если класс не аннотирован {@link Component} или бин с таким именем уже существует
     */
    public void register(Class<?> beanClass) {
        validateComponent(beanClass);
        String beanName = decapitalize(beanClass.getSimpleName());
        registerInternal(beanName, beanClass);
    }

    /**
     * Регистрирует класс с явно указанным именем.
     *
     * @param name      имя бина
     * @param beanClass класс, помеченный {@link Component}
     * @throws IllegalArgumentException если класс не аннотирован {@link Component} или бин с таким именем уже существует
     */
    public void register(String name, Class<?> beanClass) {
        validateComponent(beanClass);
        registerInternal(name, beanClass);
    }

    private void registerInternal(String name, Class<?> beanClass) {
        if (beanDefinitions.containsKey(name)) {
            String msg = "Bean with name '" + name + "' already registered";
            logger.error(msg);
            throw new IllegalArgumentException(msg);
        }
        beanDefinitions.put(name, new BeanDefinition(name, beanClass));
        logger.debug("Registered bean: name='{}', class={}", name, beanClass.getName());
    }

    private void validateComponent(Class<?> clazz) {
        if (!clazz.isAnnotationPresent(Component.class)) {
            String msg = "Class " + clazz.getName() + " is not annotated with @Component";
            logger.error(msg);
            throw new IllegalArgumentException(msg);
        }
    }

    /**
     * Возвращает бин по типу. Если подходящих бинов несколько – выбрасывается {@link NonUniqueBeanException},
     * если ни одного – {@link NoSuchBeanException}. Бин создаётся лениво при первом запросе.
     *
     * @param requiredType требуемый тип
     * @param <T>          тип бина
     * @return экземпляр бина
     */
    @SuppressWarnings("unchecked")
    public <T> T getBean(Class<T> requiredType) {
        logger.info("Getting bean by type: {}", requiredType.getName());
        List<BeanDefinition> candidates = beanDefinitions.values().stream()
                .filter(def -> requiredType.isAssignableFrom(def.beanClass))
                .collect(Collectors.toList());

        if (candidates.isEmpty()) {
            String msg = "No bean found for type " + requiredType.getName();
            logger.error(msg);
            throw new NoSuchBeanException(msg);
        }
        if (candidates.size() > 1) {
            String msg = "Multiple beans found for type " + requiredType.getName() +
                    ": " + candidates.stream().map(BeanDefinition::getName).collect(Collectors.joining(", "));
            logger.error(msg);
            throw new NonUniqueBeanException(msg);
        }

        String beanName = candidates.get(0).getName();
        return (T) getBeanInstance(beanName);
    }

    /**
     * Возвращает бин по имени. Бин создаётся лениво при первом запросе.
     *
     * @param name имя бина
     * @return экземпляр бина
     * @throws NoSuchBeanException если бин с таким именем не зарегистрирован
     */
    public Object getBean(String name) {
        logger.info("Getting bean by name: {}", name);
        if (!beanDefinitions.containsKey(name)) {
            String msg = "No bean found with name '" + name + "'";
            logger.error(msg);
            throw new NoSuchBeanException(msg);
        }
        return getBeanInstance(name);
    }

    /**
     * Возвращает бин по имени и проверяет совместимость с требуемым типом.
     *
     * @param name         имя бина
     * @param requiredType требуемый тип
     * @param <T>          тип бина
     * @return экземпляр бина
     * @throws NoSuchBeanException        если бин с таким именем не зарегистрирован
     * @throws BeanTypeMismatchException  если тип бина не совместим с requiredType
     */
    @SuppressWarnings("unchecked")
    public <T> T getBean(String name, Class<T> requiredType) {
        logger.info("Getting bean by name '{}' and type {}", name, requiredType.getName());
        Object bean = getBean(name);
        if (!requiredType.isAssignableFrom(bean.getClass())) {
            String msg = "Bean '" + name + "' of type " + bean.getClass().getName() +
                    " is not assignable to " + requiredType.getName();
            logger.error(msg);
            throw new BeanTypeMismatchException(msg);
        }
        return (T) bean;
    }

    /**
     * Проверяет, зарегистрирован ли бин с указанным именем (даже если ещё не создан).
     *
     * @param name имя бина
     * @return true, если определение существует
     */
    public boolean containsBean(String name) {
        boolean exists = beanDefinitions.containsKey(name);
        logger.debug("containsBean('{}') = {}", name, exists);
        return exists;
    }

    /**
     * Проверяет, существует ли ровно один бин указанного типа (по определениям).
     *
     * @param type тип бина
     * @return true, если существует ровно один бин данного типа
     */
    public boolean containsBean(Class<?> type) {
        long count = beanDefinitions.values().stream()
                .filter(def -> type.isAssignableFrom(def.beanClass))
                .count();
        boolean result = count == 1;
        logger.debug("containsBean({}) = {}", type.getName(), result);
        return result;
    }

    /**
     * Освобождает ресурсы – очищает кэш созданных экземпляров бинов.
     * Определения бинов остаются, поэтому при последующих вызовах getBean бины будут созданы заново.
     */
    public void close() {
        logger.info("Closing container, clearing bean instances");
        beanInstances.clear();
    }

    /**
     * Возвращает экземпляр бина по имени (создаёт, если ещё не создан).
     */
    private Object getBeanInstance(String name) {
        return beanInstances.computeIfAbsent(name, n -> {
            BeanDefinition def = beanDefinitions.get(n);
            logger.debug("Creating bean instance for '{}'", n);
            Object instance = createBeanInstance(def.beanClass);
            autowireFields(instance);
            logger.debug("Bean '{}' created and wired", n);
            return instance;
        });
    }

    /**
     * Создаёт экземпляр класса, определяя подходящий конструктор:
     * <ul>
     *   <li>если есть ровно один конструктор с @Autowired – используется он;</li>
     *   <li>иначе используется публичный конструктор без параметров;</li>
     *   <li>если ни один из вариантов не подходит – выбрасывается исключение.</li>
     * </ul>
     *
     * @param clazz класс для создания
     * @return созданный экземпляр (поля ещё не внедрены)
     * @throws IllegalStateException    если нет подходящего конструктора или несколько @Autowired-конструкторов
     * @throws BeanCreationException    если рефлексивный вызов конструктора провалился
     */
    private Object createBeanInstance(Class<?> clazz) {
        logger.debug("Creating instance of {}", clazz.getName());
        Constructor<?>[] constructors = clazz.getDeclaredConstructors();

        // Ищем конструкторы с @Autowired
        List<Constructor<?>> autowiredConstructors = Arrays.stream(constructors)
                .filter(c -> c.isAnnotationPresent(Autowired.class))
                .collect(Collectors.toList());

        if (autowiredConstructors.size() > 1) {
            String msg = "Multiple @Autowired constructors found in " + clazz.getName();
            logger.error(msg);
            throw new IllegalStateException(msg);
        }

        if (autowiredConstructors.size() == 1) {
            // Используем @Autowired-конструктор
            return createBeanWithAutowiredConstructor(autowiredConstructors.get(0));
        }

        // Нет @Autowired-конструктора – ищем публичный конструктор без параметров
        try {
            Constructor<?> defaultConstructor = clazz.getDeclaredConstructor();
            if (defaultConstructor.isAccessible() || java.lang.reflect.Modifier.isPublic(defaultConstructor.getModifiers())) {
                defaultConstructor.setAccessible(true);
                Object instance = defaultConstructor.newInstance();
                logger.debug("Created instance via default constructor");
                return instance;
            } else {
                throw   new IllegalStateException("No accessible default constructor in " + clazz.getName());
            }
        } catch (NoSuchMethodException e) {
            String msg = "No suitable constructor found in " + clazz.getName() +
                    " (no @Autowired constructor and no default constructor)";
            logger.error(msg);
            throw new IllegalStateException(msg, e);
        } catch (Exception e) {
            String msg = "Failed to create instance of " + clazz.getName() + " via default constructor";
            logger.error(msg, e);
            throw new BeanCreationException(msg, e);
        }
    }

    /**
     * Создаёт экземпляр, используя конструктор, помеченный @Autowired.
     * Для каждого параметра конструктора получает соответствующий бин из контейнера.
     *
     * @param constructor конструктор с аннотацией @Autowired
     * @return созданный экземпляр (зависимости через конструктор уже внедрены)
     * @throws NoSuchBeanException       если для какого-то параметра не найден бин
     * @throws NonUniqueBeanException    если для параметра найдено несколько кандидатов
     * @throws BeanCreationException     если вызов конструктора провалился
     */
    private Object createBeanWithAutowiredConstructor(Constructor<?> constructor) {
        logger.debug("Creating instance via @Autowired constructor: {}", constructor);
        Class<?>[] paramTypes = constructor.getParameterTypes();
        Object[] args = new Object[paramTypes.length];

        for (int i = 0; i < paramTypes.length; i++) {
            // Разрешаем зависимость по типу (как в getBean(Class))
            args[i] = resolveBeanByType(paramTypes[i]);
        }

        try {
            constructor.setAccessible(true);
            Object instance = constructor.newInstance(args);
            logger.debug("Instance created via @Autowired constructor");
            return instance;
        } catch (Exception e) {
            String msg = "Failed to invoke constructor " + constructor + " for " + constructor.getDeclaringClass().getName();
            logger.error(msg, e);
            throw new BeanCreationException(msg, e);
        }
    }

    /**
     * Внедряет зависимости в поля, помеченные @Autowired.
     * Рекурсивно обходит поля класса (включая приватные и унаследованные).
     *
     * @param instance экземпляр, в который внедряются поля
     * @throws NoSuchBeanException    если для поля не найден бин
     * @throws NonUniqueBeanException если для поля найдено несколько кандидатов
     */
    private void autowireFields(Object instance) {
        Class<?> clazz = instance.getClass();
        logger.debug("Autowiring fields for instance of {}", clazz.getName());

        // Обходим все поля класса и его суперклассов (кроме Object)
        while (clazz != null && clazz != Object.class) {
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (field.isAnnotationPresent(Autowired.class)) {
                    logger.debug("Autowiring field: {}", field.getName());
                    Class<?> fieldType = field.getType();
                    Object dependency = resolveBeanByType(fieldType);
                    try {
                        field.setAccessible(true);
                        field.set(instance, dependency);
                        logger.debug("Injected dependency into field '{}'", field.getName());
                    } catch (IllegalAccessException e) {
                        String msg = "Failed to set field " + field.getName() + " in " + instance.getClass().getName();
                        logger.error(msg, e);
                        throw new RuntimeException(msg, e);
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
    }

    /**
     * Разрешает зависимость по типу: находит единственный бин, совместимый с указанным типом.
     * Используется для параметров конструктора и полей.
     *
     * @param type требуемый тип
     * @return экземпляр бина
     * @throws NoSuchBeanException    если нет подходящих бинов
     * @throws NonUniqueBeanException если найдено несколько подходящих бинов
     */
    private Object resolveBeanByType(Class<?> type) {
        logger.debug("Resolving dependency by type: {}", type.getName());
        List<String> candidateNames = beanDefinitions.values().stream()
                .filter(def -> type.isAssignableFrom(def.beanClass))
                .map(BeanDefinition::getName)
                .collect(Collectors.toList());

        if (candidateNames.isEmpty()) {
            String msg = "No bean found for required type " + type.getName();
            logger.error(msg);
            throw new NoSuchBeanException(msg);
        }
        if (candidateNames.size() > 1) {
            String msg = "Multiple beans found for type " + type.getName() +
                    ": " + String.join(", ", candidateNames);
            logger.error(msg);
            throw new NonUniqueBeanException(msg);
        }

        String beanName = candidateNames.get(0);
        return getBeanInstance(beanName);
    }

    /**
     * Преобразует имя класса в имя бина с маленькой буквы.
     * (например, UserService -> userService)
     */
    private static String decapitalize(String name) {
        if (name == null || name.isEmpty()) return name;
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    private static class BeanDefinition {
        private final String name;
        private final Class<?> beanClass;

        BeanDefinition(String name, Class<?> beanClass) {
            this.name = name;
            this.beanClass = beanClass;
        }

        String getName() { return name; }
        Class<?> getBeanClass() { return beanClass; }
    }
}