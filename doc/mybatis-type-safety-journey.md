# MyBatis ResultMap 集合字段类型安全 — 完整记录

> 日期：2026-07-03 ~ 2026-07-14
> 目标：向 MyBatis 上游提交 PR，修复 ResultMap 中 `<collection ofType>` 与实体字段泛型不匹配在编译/启动期无法发现的问题

---

## 目录

- [1. 问题场景](#1-问题场景)
  - [1.1 项目结构](#11-项目结构)
  - [1.2 错误配置](#12-错误配置)
  - [1.3 表现](#13-表现)
  - [1.4 完整复现步骤](#14-完整复现步骤)
- [2. 根因分析](#2-根因分析)
- [3. 源码级修复方案](#3-源码级修复方案)
- [4. MyBatis-3 源码改动详情](#4-mybatis-3-源码改动详情)
- [5. 配置使用方式](#5-配置使用方式)
- [6. 构建与测试](#6-构建与测试)
- [7. PR 提交记录](#7-pr-提交记录)
- [附录](#附录)

---

## 1. 问题场景

### 1.1 项目结构

```
mp-demo/
├── pom.xml
├── src/main/java/com/example/mpdemo/
│   ├── MpDemoApplication.java
│   ├── entity/
│   │   ├── Group.java          # private List<User> users; ← 核心字段
│   │   ├── User.java           # id, name, groupId
│   │   └── UserError.java      # 故意创建的错误实体（与 User 字段不同）
│   ├── mapper/
│   │   ├── GroupMapper.java    # selectAllWithUsers()
│   │   └── GroupMapper.xml     # ★ ofType="UserError"（故意埋的 BUG）
│   ├── service/
│   │   ├── GroupService.java
│   │   └── impl/GroupServiceImpl.java
│   ├── controller/
│   │   └── GroupController.java  # GET /api/groups/with-users (BUG版) + /with-users-correct (正确版)
│   └── config/
│       └── MyBatisResultMapValidator.java  # 启动时扫描校验器（方案 C）
└── src/main/resources/
    ├── application.properties
    ├── schema.sql              # DDL，启动自动执行
    ├── data.sql                # 测试数据，启动自动填充
    └── mapper/
        └── GroupMapper.xml
```

### 1.2 错误配置

**GroupMapper.xml**（关键片段 — 这个 Bug 是故意的）：

```xml
<!-- ============================================================
     带有 BUG 的 ResultMap：ofType 故意写成了 UserError
     但 Group 实体字段定义为 List<User>，类型不匹配！
     启动时和查询时都不会报错，只在 .getUsers().get(0) 时炸
     ============================================================ -->
<resultMap id="GroupWithUsersMap" type="com.example.mpdemo.entity.Group">
    <id property="id" column="g_id"/>
    <result property="name" column="g_name"/>
    <collection property="users"
                ofType="com.example.mpdemo.entity.UserError">  <!-- ★ BUG: 应该是 User！ -->
        <id property="id" column="u_id"/>
        <result property="name" column="u_name"/>
        <result property="groupId" column="u_group_id"/>
    </collection>
</resultMap>

<!-- 正确版本作为对照 -->
<resultMap id="GroupWithUsersMapCorrect" type="com.example.mpdemo.entity.Group">
    <id property="id" column="g_id"/>
    <result property="name" column="g_name"/>
    <collection property="users" ofType="com.example.mpdemo.entity.User">  <!-- 正确 -->
        <id property="id" column="u_id"/>
        <result property="name" column="u_name"/>
        <result property="groupId" column="u_group_id"/>
    </collection>
</resultMap>
```

**Group.java**（实体字段的实际泛型定义）：

```java
@Data
public class Group {
    private Long id;
    private String name;
    private List<User> users;  // ★ 编译期保证元素类型是 User
}
```

**User.java**：

```java
@Data
public class User {
    private Long id;
    private String name;
    private Long groupId;
}
```

**UserError.java**（与 User 字段结构不同，类型完全不兼容）：

```java
@Data
public class UserError {
    private Long id;
    private String errorMessage;   // ← 和 User 的 name 字段名不同
    private String errorCode;      // ← User 没有这个字段
}
```

### 1.3 表现

| 操作 | 结果 | 说明 |
|------|------|------|
| `mvn spring-boot:run` | 正常启动 | MyBatis 不校验 ofType |
| `GET /api/groups/with-users` | HTTP 200，返回 JSON | 数据看起来完整 |
| `List<Group> groups = service.listAllWithUsers()` | 正常返回 List | Java 泛型擦除导致不报错 |
| `groups.get(0).getUsers()` | 返回 List | 看起来正常，里面有东西 |
| `groups.get(0).getUsers().size()` | 返回正确的数量 | 连数量都是对的 |
| `User user = groups.get(0).getUsers().get(0)` | **ClassCastException** | `UserError cannot be cast to User` |
| `for (User u : groups.get(0).getUsers())` | **ClassCastException** | 增强 for 循环也会炸 |

**关键洞察**：这是一个"静默成功、运行时炸"的隐蔽 Bug。HTTP 状态码 200，JSON 数据完整，`getUsers()` 返回非空列表——一切看起来都对，直到你实际把元素当作 `User` 使用的那一刻。

### 1.4 完整复现步骤

#### 环境要求

| 依赖 | 版本 | 备注 |
|------|------|------|
| JDK | 8+/21 | 项目 `<java.version>` 设为 21 |
| Maven | 3.6+ | — |
| 数据库 | H2 内存库 | 无需安装 MySQL，启动即用 |
| 端口 | 9099 | 在 `application.properties` 中配置 |

#### Step 1：确认项目结构

```bash
cd D:\git\mp-demo
ls src/main/java/com/example/mpdemo/entity/
# 预期输出：Group.java  User.java  UserError.java
```

#### Step 2：启动项目

```bash
mvn clean spring-boot:run
```

观察控制台日志。预期输出：

```
  .   ____          _            __ _ _
 /\\ / ___'_ __ _ _(_)_ __  __ _ \ \ \ \
( ( )\___ | '_ | '_| | '_ \/ _` | \ \ \ \
 \\/  ___)| |_)| | | | | || (_| |  ) ) ) )
  '  |____| .__|_| |_|_| |_\__, | / / / /
 =========|_|==============|___/=/_/_/_/
 :: Spring Boot ::  (v2.7.18)

...（省略其它启动日志）
Tomcat started on port(s): 9099 with context path ''
```

**没有任何错误提示。Bug 在启动阶段完全不可见。**

#### Step 3：调 BUG 版 API — 查看返回值

```bash
curl -s http://localhost:9099/api/groups/with-users | python -m json.tool
```

响应（看起来完全正常）：

```json
[
    {
        "id": 1,
        "name": "开发组",
        "users": [
            {
                "id": 1,
                "name": "张三",
                "groupId": 1
            },
            {
                "id": 2,
                "name": "李四",
                "groupId": 1
            }
        ]
    }
]
```

- HTTP 状态码：**200**
- 数据量：1 个 Group，含 2 个 User
- JSON 格式：**完全正确，没有任何异常**

**到这里为止，开发者会认为一切正常。**

#### Step 4：触发 ClassCastException（在代码中）

```java
List<Group> groups = groupService.listAllWithUsers();     // ← 不报错
System.out.println("groups size: " + groups.size());      // ← 输出 1

List<User> users = groups.get(0).getUsers();              // ← 不报错
System.out.println("users size: " + users.size());        // ← 输出 2

// ★ 在这里炸！
User firstUser = users.get(0);
System.out.println(firstUser.getName());
```

抛出的异常：

```
java.lang.ClassCastException:
    class com.example.mpdemo.entity.UserError
    cannot be cast to class com.example.mpdemo.entity.User
    (com.example.mpdemo.entity.UserError and com.example.mpdemo.entity.User
     are in unnamed module of loader 'app')
```

堆栈中不会出现 MyBatis 的任何字样——因为 MyBatis 在反射设值时就已经种下了错误的对象，`ClassCastException` 是在 JVM 的 `checkcast` 字节码指令处抛出的。

#### 复现总结

| 步骤 | 操作 | 预期行为 | 实际行为 | 是否暴露 Bug |
|------|------|---------|---------|------------|
| 启动 | `mvn spring-boot:run` | 无报错 | 无报错 | 否 |
| API 调用 | `GET /api/groups/with-users` | HTTP 200 + 数据 | HTTP 200 + 数据 | 否 |
| JSON 检查 | 肉眼观察响应 | 数据完整 | 数据完整 | 否 |
| `listAllWithUsers()` | 拿到 List | 正常 | 正常 | 否 |
| `getUsers()` | 拿到嵌套 List | 正常 | 正常 | 否 |
| **`getUsers().get(0)`** | **拿到 User 对象** | **正常** | **ClassCastException** | **是** |

---

## 2. 根因分析

### 2.1 完整调用链路

```
客户端请求
    │
    ▼
GroupController.listAllWithUsers()
    │
    ▼
GroupServiceImpl.listAllWithUsers()
    │
    ▼
GroupMapper.selectAllWithUsers()
    │  此方法的 ResultMap 引用 GroupWithUsersMap
    │
    ▼
DefaultResultSetHandler.handleResultSet()
    │  遍历 ResultSet，每行调用 applyAutomaticMappings() + applyPropertyMappings()
    │
    ▼
DefaultResultSetHandler.createResultObject(ResultMap, ...)
    │  ResultMap.getType() ← Group.class
    │  通过 MetaObject 创建 Group 实例
    │
    ▼
MetaObject.setValue("users", listOfUserError)
    │  ★ 关键点：此处 reflection 调用 Group.setUsers(List)
    │  JVM 运行时方法签名是 setUsers(List)，没有泛型约束
    │  List<UserError> 被当作 List 传入，零报错
    │
    ▼
Controller 返回给 Jackson 序列化
    │  Jackson 通过 getUsers() 拿到 List
    │  遍历时调用 .get(0) 拿到 Object
    │  Jackson 反射读取每个对象的字段 → JSON
    │
    ▼
HTTP 200 （整个流程没有 ClassCastException）
```

### 2.2 为什么 Java 泛型擦除是帮凶

编译期：

```java
// Group.java
private List<User> users;   // 编译器知道元素类型是 User

// 编译器强制检查：
Group group = new Group();
group.setUsers(new ArrayList<String>());  // ← 编译失败，类型不匹配
```

运行时（字节码层面）：

```java
// 经过泛型擦除后，Group.class 中：
private List users;   // ← 就是 raw List！

// setUsers 方法的签名：
// 编译期：void setUsers(List<User>)
// 运行时：void setUsers(List)    ← 泛型信息被擦除！
```

MyBatis 通过反射机制调用 `Method.invoke(target, args)`。JVM 在执行 `setUsers` 时只会检查参数是不是 `List` 类型——任何 `List` 的子类都能通过，`ArrayList<UserError>` 当然也能通过。`checkcast` 指令只在**从 List 中取出元素并赋值给 `User` 类型变量**时才执行，而 MyBatis 不会主动做这件事。

### 2.3 MyBatis 设计哲学

MyBatis（前身 iBATIS）诞生于 **2002 年**，比 Java 泛型（2004 年引入，Java 5）早了整整两年。其核心理念从未改变：

> "XML 配置是真理，Java 对象只是被动载体。开发者写的 ofType 是什么，我就创建什么对象，不做任何质疑。"

这一理念贯穿 MyBatis 的每个角落：
- `#{}` 里属性名写错了 → 不报错，`setValue()` 静默失败
- `<result column>` 写错了 → 不报错，字段值为 null
- **`ofType` 写错了 → 不报错，等到你用元素的时候才炸**

### 2.4 同类框架对比

| 框架 | 行为 | 校验时机 |
|------|------|---------|
| **Hibernate / JPA** | `@OneToMany` 关联类型不匹配 → **启动时抛异常** | 容器初始化 |
| **JOOQ** | 生成强类型代码 → **编译期报错** | 编译期 |
| **MyBatis** | `ofType` 与泛型不匹配 → **静默成功** | **无校验** |

### 2.5 类型安全缺口的本质

这不是 JVM 的 Bug，也不是 MyBatis "写错了"——是 **MyBatis 在设计时就选择不做运行时类型交叉校验**。

但问题是：**这个校验明明可以做。**

- Java 泛型信息虽然在运行时擦除，但在字节码的 `Signature` 属性中是保留的
- 反射可以拿到 `Field.getGenericType()` → `ParameterizedType` → 实际类型参数
- MyBatis 在 `addResultMap()` 时手中就同时握着 `type`（实体类）和 `resultMappings`（ofType）
- **比对两个类型而已，成本几乎为零**

---

## 3. 源码级修复方案

### 3.1 最佳插入点

`org.apache.ibatis.session.Configuration.addResultMap()`——MyBatis 核心 Configuration 类中添加 ResultMap 的方法。

此时手中同时握着三样信息：

| 信息 | 来源 | 示例值 |
|------|------|--------|
| 实体类 | `rm.getType()` | `Group.class` |
| 字段名 | `mapping.getProperty()` | `"users"` |
| XML 声明的元素类型 | 嵌套 ResultMap 的 `type` 或 `mapping.getJavaType()` | `UserError.class` |
| 字段的泛型参数 | `MetaClass.getGenericSetterType(property)` | `List<User>` → `User.class` |

只需要三步即可完成校验：

```java
// 1. 通过 MetaClass 解析 setter 的泛型签名
MetaClass metaClass = MetaClass.forClass(entityType, reflectorFactory);
Map.Entry<Type, Class<?>> setterType = metaClass.getGenericSetterType(property);

// 2. 提取集合泛型元素类型
Class<?> expectedType = extractCollectionElementType(setterType);  // → User.class

// 3. 比对
if (!expectedType.isAssignableFrom(declaredType)) {
    throw new BuilderException("类型不匹配！");
}
```

使用 `isAssignableFrom` 而非 `equals` 的理由：如果 `List<BaseUser>` 中存的是 `AdminUser extends BaseUser`，这是合法的。

### 3.2 为什么选择 MyBatis-3 上游

最初尝试向 MyBatis-Plus 提交 PR（#7149），但维护者 miemieYaho 关闭了 PR，理由是"你应该去找 mybatis"——因为这个问题是 MyBatis 核心的设计缺陷，应该在原生 MyBatis 中修复，而不是在 MP 层面打补丁。

因此转向 **MyBatis-3 原生项目**（`mybatis/mybatis-3`）提交 PR。

MyBatis-3 相比 MP 版的优势：
- **只需改 2 个核心文件**（`Configuration.java` + `XMLConfigBuilder.java`），MP 版需要改 4 个
- **不需要 `ReflectionKit`**：MyBatis-3 已有 `MetaClass.getGenericSetterType()` 返回 `Entry<Type, Class<?>>`，能直接解析泛型元素类型
- **不需要 Spring Boot Properties 绑定**：MyBatis-3 核心项目没有 Spring Boot 模块，配置通过 XML `<settings>` 或编程方式

---

## 4. MyBatis-3 源码改动详情

### 4.1 改动清单

| 文件 | 路径 | 改动量 | 内容 |
|------|------|--------|------|
| `Configuration.java` | `src/main/java/org/apache/ibatis/session/` | +147 行 | 加 `strictResultMapCollectionTypeCheck` 字段、getter/setter、`addResultMap()` 钩子、3 个验证方法 |
| `XMLConfigBuilder.java` | `src/main/java/org/apache/ibatis/builder/xml/` | +3 行 | 在 `settingsElement()` 中添加设置映射，使 XML `<settings>` 配置生效 |
| 测试文件 | `src/test/java/org/apache/ibatis/submitted/strict_collection/` | ~280 行 | 6 个 Java 文件 + 4 个资源文件，3 个测试用例 |

### 4.2 Configuration.java 改动

#### 新增字段（第 125 行）

```java
protected boolean strictResultMapCollectionTypeCheck;
```

默认 `false`，opt-in 模式，向后兼容。

#### 新增 getter/setter（第 350-376 行）

```java
/**
 * @since 3.6.0
 */
public boolean isStrictResultMapCollectionTypeCheck() {
    return strictResultMapCollectionTypeCheck;
}

/**
 * @since 3.6.0
 */
public void setStrictResultMapCollectionTypeCheck(boolean strictResultMapCollectionTypeCheck) {
    this.strictResultMapCollectionTypeCheck = strictResultMapCollectionTypeCheck;
}
```

#### 修改 addResultMap() 方法（第 825-832 行）

在原有逻辑末尾添加验证钩子：

```java
public void addResultMap(ResultMap rm) {
    resultMaps.put(rm.getId(), rm);
    checkLocallyForDiscriminatedNestedResultMaps(rm);
    checkGloballyForDiscriminatedNestedResultMaps(rm);
    if (strictResultMapCollectionTypeCheck) {       // ★ 新增
        validateCollectionResultMapTypes(rm);
    }
}
```

#### 新增 validateCollectionResultMapTypes() 方法（第 848-870 行）

遍历 ResultMap 的所有 ResultMapping，对每个 collection 类型映射进行类型校验：

```java
/**
 * @since 3.6.0
 */
private void validateCollectionResultMapTypes(ResultMap rm) {
    Class<?> entityType = rm.getType();
    MetaClass metaClass = MetaClass.forClass(entityType, reflectorFactory);
    for (ResultMapping mapping : rm.getResultMappings()) {
        if (mapping.getProperty() == null) {
            continue;
        }
        Class<?> expectedElementType = resolveExpectedCollectionElementType(metaClass, mapping.getProperty());
        if (expectedElementType == null) {
            continue; // 非集合字段，跳过
        }
        Class<?> declaredElementType = resolveDeclaredElementType(mapping);
        if (declaredElementType == null) {
            continue; // 无法确定声明类型，跳过
        }
        if (!expectedElementType.isAssignableFrom(declaredElementType)) {
            throw new BuilderException("ResultMap '" + rm.getId() + "': "
                + "Collection property '" + mapping.getProperty() + "' "
                + "expects elements of type '" + expectedElementType.getName() + "' "
                + "but XML declares '" + declaredElementType.getName() + "'. "
                + "Please check the 'ofType' attribute on your <collection> element.");
        }
    }
}
```

#### 新增 resolveExpectedCollectionElementType() 方法（第 889-906 行）

利用 MyBatis 已有的 `MetaClass.getGenericSetterType()` 解析实体字段泛型元素类型：

```java
/**
 * @since 3.6.0
 */
private Class<?> resolveExpectedCollectionElementType(MetaClass metaClass, String property) {
    if (!metaClass.hasSetter(property)) {
        return null;
    }
    Map.Entry<Type, Class<?>> setterType = metaClass.getGenericSetterType(property);
    Class<?> rawType = setterType.getValue();
    if (rawType == null || !Collection.class.isAssignableFrom(rawType)) {
        return null; // 不是集合类型，跳过
    }
    Type genericType = setterType.getKey();
    if (genericType instanceof ParameterizedType) {
        Type[] typeArgs = ((ParameterizedType) genericType).getActualTypeArguments();
        if (typeArgs.length == 1 && typeArgs[0] instanceof Class) {
            return (Class<?>) typeArgs[0];
        }
    }
    return null;
}
```

#### 新增 resolveDeclaredElementType() 方法（第 928-942 行）

从嵌套 ResultMap 或 javaType 属性解析声明类型：

```java
/**
 * @since 3.6.0
 */
private Class<?> resolveDeclaredElementType(ResultMapping mapping) {
    String nestedResultMapId = mapping.getNestedResultMapId();
    if (nestedResultMapId != null) {
        ResultMap nestedResultMap = getResultMap(nestedResultMapId);
        if (nestedResultMap != null) {
            return nestedResultMap.getType();
        }
        return null;
    }
    Class<?> javaType = mapping.getJavaType();
    if (javaType != null && !Collection.class.isAssignableFrom(javaType)) {
        return javaType;
    }
    return null;
}
```

### 4.3 XMLConfigBuilder.java 改动

在 `settingsElement()` 方法末尾（第 295-296 行）添加设置映射：

```java
configuration.setNullableOnForEach(booleanValueOf(props.getProperty("nullableOnForEach"), false));
// ★ 新增：使 strictResultMapCollectionTypeCheck 能通过 XML <settings> 配置生效
configuration.setStrictResultMapCollectionTypeCheck(
    booleanValueOf(props.getProperty("strictResultMapCollectionTypeCheck"), false));
```

**为什么需要这一行？** `XMLConfigBuilder.settingsAsProperties()` 会校验设置名是否有对应的 setter（我们加了 setter，所以校验能通过），但 `settingsElement()` 才是真正读取值并调用 setter 的地方。如果少了这一行，设置名通过校验但值被静默忽略，strict check 始终保持默认值 `false`。

---

## 5. 配置使用方式

`strictResultMapCollectionTypeCheck` 默认为 `false`（opt-in），需要手动开启。支持以下三种配置方式：

### 5.1 方式一：XML 配置（mybatis-config.xml）

在 `mybatis-config.xml` 的 `<settings>` 中添加：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE configuration
    PUBLIC "-//mybatis.org//DTD Config 3.0//EN"
    "http://mybatis.org/dtd/mybatis-3-config.dtd">
<configuration>
    <settings>
        <!-- 其他设置... -->
        <setting name="strictResultMapCollectionTypeCheck" value="true"/>
    </settings>
</configuration>
```

**生效原理**：`XMLConfigBuilder.settingsElement()` 读取该属性并调用 `configuration.setStrictResultMapCollectionTypeCheck(true)`。

### 5.2 方式二：编程式配置（Java 代码）

直接在 Java 代码中设置：

```java
// 原生 MyBatis
Configuration configuration = new Configuration();
configuration.setStrictResultMapCollectionTypeCheck(true);

SqlSessionFactory sqlSessionFactory = new SqlSessionFactoryBuilder()
    .build(configuration);
```

### 5.3 方式三：Spring Boot 集成（mybatis-spring-boot-starter）

如果使用 `mybatis-spring-boot-starter`，在 `application.yml` 中配置：

```yaml
mybatis:
  configuration:
    strict-result-map-collection-type-check: true
```

或 `application.properties`：

```properties
mybatis.configuration.strict-result-map-collection-type-check=true
```

**生效原理**：`mybatis-spring-boot-starter` 会把 `mybatis.configuration.*` 前缀的属性绑定到 `org.apache.ibatis.session.Configuration` 的对应 setter 上。因为 `Configuration` 已经有了 `setStrictResultMapCollectionTypeCheck(boolean)` 方法，Spring Boot 的 relaxed binding 会自动完成绑定。

### 5.4 开启后的效果

开启 `strictResultMapCollectionTypeCheck=true` 后，如果 XML 中的 `ofType` 与实体字段泛型不匹配，**应用启动时**就会抛出异常，而不是等到运行时才 `ClassCastException`：

```
org.apache.ibatis.builder.BuilderException:
    ResultMap 'GroupWithUsersMap':
    Collection property 'users'
    expects elements of type 'com.example.entity.User'
    but XML declares 'com.example.entity.UserError'.
    Please check the 'ofType' attribute on your <collection> element.
```

### 5.5 使用示例

#### 实体类

```java
public class Group {
    private Long id;
    private String name;
    private List<User> users;  // 泛型元素类型是 User

    // getter/setter...
}
```

#### 正确的 XML 映射（启动正常）

```xml
<resultMap id="GroupWithUsersMap" type="com.example.entity.Group">
    <id property="id" column="g_id"/>
    <result property="name" column="g_name"/>
    <collection property="users" ofType="com.example.entity.User">
        <id property="id" column="u_id"/>
        <result property="name" column="u_name"/>
    </collection>
</resultMap>
```

#### 错误的 XML 映射（启动即报错）

```xml
<resultMap id="GroupWithUsersMap" type="com.example.entity.Group">
    <id property="id" column="g_id"/>
    <result property="name" column="g_name"/>
    <!-- ofType 写成 UserError，与 List<User> 不匹配 → 启动抛 BuilderException -->
    <collection property="users" ofType="com.example.entity.UserError">
        <id property="id" column="u_id"/>
        <result property="name" column="u_name"/>
    </collection>
</resultMap>
```

#### 支持继承层次

```java
// 父类
public class BaseUser { ... }

// 子类
public class AdminUser extends BaseUser { ... }

// 实体字段
public class Group {
    private List<BaseUser> users;  // 泛型是 BaseUser
}
```

```xml
<!-- ofType 用子类 AdminUser → 合法，因为 BaseUser.isAssignableFrom(AdminUser) = true -->
<collection property="users" ofType="com.example.entity.AdminUser">
    ...
</collection>
```

---

## 6. 构建与测试

### 6.1 测试文件结构

```
src/test/java/org/apache/ibatis/submitted/strict_collection/
├── Group.java                       # 实体类，含 List<User> users
├── User.java                        # 用户实体
├── WrongUser.java                   # 错误类型实体
├── StrictCollectionMapper.java      # 正确映射的 Mapper 接口
├── StrictCollectionWrongMapper.java # 错误映射的 Mapper 接口
└── StrictCollectionTypeCheckTest.java  # 3 个测试用例

src/test/resources/org/apache/ibatis/submitted/strict_collection/
├── mybatis-config.xml               # MyBatis 配置（开启 strict check）
├── StrictCollectionMapper.xml       # 正确的 ResultMap
├── StrictCollectionWrongMapper.xml  # ofType 写错的 ResultMap
└── CreateDB.sql                     # H2 数据库初始化 SQL
```

### 6.2 测试用例

```java
class StrictCollectionTypeCheckTest {

    // 1. ofType 类型匹配 → 正常查询，返回数据
    @Test
    void shouldPassWhenOfTypeMatchesFieldGenericType() { ... }

    // 2. ofType 类型不匹配 → 启动抛 BuilderException
    @Test
    void shouldThrowWhenOfTypeMismatch() { ... }

    // 3. strict check 关闭时 → 不校验，静默通过（向后兼容）
    @Test
    void shouldNotCheckWhenStrictCheckIsDisabled() { ... }
}
```

### 6.3 运行测试

```bash
cd C:\Users\Administrator\IdeaProjects\mybatis-3

# 使用 Maven Wrapper（推荐，自动下载正确的 Maven 版本）
java -Dmaven.multiModuleProjectDirectory="$(pwd)" \
  -cp ".mvn/wrapper/maven-wrapper.jar" \
  org.apache.maven.wrapper.MavenWrapperMain \
  test -Dtest=StrictCollectionTypeCheckTest \
  -Denforcer.skip=true -Dmodernizer.skip=true

# 预期输出：
# Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
```

> **注意**：
> - `-Denforcer.skip=true`：MyBatis-3 的 enforcer 插件要求 Maven 3.9.16+，如果系统 Maven 版本较低需要跳过
> - `-Dmodernizer.skip=true`：上游已有代码会触发 Modernizer 规则（如 `Prefer java.util.List.of()`），与我们的改动无关

### 6.4 代码格式化

MyBatis-3 要求提交的代码通过格式化检查：

```bash
# 格式化代码
java -Dmaven.multiModuleProjectDirectory="$(pwd)" \
  -cp ".mvn/wrapper/maven-wrapper.jar" \
  org.apache.maven.wrapper.MavenWrapperMain \
  formatter:format impsort:sort \
  -Denforcer.skip=true -Dmodernizer.skip=true

# 验证格式
java -Dmaven.multiModuleProjectDirectory="$(pwd)" \
  -cp ".mvn/wrapper/maven-wrapper.jar" \
  org.apache.maven.wrapper.MavenWrapperMain \
  formatter:validate impsort:check \
  -Denforcer.skip=true -Dmodernizer.skip=true
```

> **注意**：`formatter:format` 可能会修改上游文件的版权年份（如 2025→2026），提交前需要用 `git checkout --` 恢复无关文件。

---

## 7. PR 提交记录

### 7.1 时间线

| 日期 | 事件 |
|------|------|
| 2026-07-03 | 发现 ofType 类型不匹配的静默 Bug |
| 2026-07-10 | 向 MyBatis-Plus 提交 PR #7149 |
| 2026-07-12 | PR #7149 被维护者 miemieYaho 关闭，建议提交到 MyBatis 上游 |
| 2026-07-13 | 将功能迁移到 MyBatis-3 原生项目 |
| 2026-07-14 | 修复 XMLConfigBuilder 设置映射 + 版权年份，推送代码，准备提 PR |

### 7.2 MyBatis-Plus PR #7149（已关闭）

- 仓库：`baomidou/mybatis-plus`
- 改动文件：4 个（`MybatisConfiguration.java`、`ReflectionKit.java`、`MybatisPlusProperties.java`、`MybatisPlusAutoConfiguration.java`）
- 结果：被关闭，维护者建议提交到 MyBatis 原生项目

### 7.3 MyBatis-3 PR（待创建）

- 仓库：`mybatis/mybatis-3`
- Fork：`gaof1026/mybatis-3`
- 分支：`feat/strict-result-map-collection-type-check`
- Commit：`15f27c5b5`（单 commit，12 文件，580 insertions, 1 deletion）
- 版本：`3.6.0-SNAPSHOT`（`@since 3.6.0`）
- PR 创建链接：https://github.com/mybatis/mybatis-3/compare/master...gaof1026:mybatis-3:feat/strict-result-map-collection-type-check
- PR 描述文件：`C:\Users\Administrator\IdeaProjects\mybatis-3\PR_DESCRIPTION.md`

### 7.4 MyBatis-3 vs MyBatis-Plus 实现对比

| 对比项 | MyBatis-3 | MyBatis-Plus |
|--------|-----------|-------------|
| 核心文件数 | 2（Configuration + XMLConfigBuilder） | 4（MybatisConfiguration + ReflectionKit + Properties + AutoConfiguration） |
| 泛型解析方式 | `MetaClass.getGenericSetterType()`（MyBatis 内置） | `ReflectionKit.getCollectionElementType()`（MP 自建工具） |
| 配置方式 | XML `<settings>` / 编程 / Spring Boot Properties | Spring Boot `application.properties` |
| 测试目录 | `submitted/strict_collection/`（遵循 submitted 惯例） | MP 自有测试目录 |
| 构建工具 | Maven | Gradle |
| 版本号 | `3.6.0-SNAPSHOT` | `3.5.7-custom-SNAPSHOT` |
| 是否使用 Lombok | 否（手写 getter/setter） | 是 |

---

## 附录 A：环境信息

| 项目 | 路径/版本 |
|------|----------|
| MyBatis-3 源码（fork） | `C:\Users\Administrator\IdeaProjects\mybatis-3` |
| MyBatis-3 版本 | `3.6.0-SNAPSHOT` |
| 构建工具 | Maven（通过 Maven Wrapper） |
| JDK | 17+（构建）/ 8+（运行） |
| mp-demo（演示项目） | `D:\git\mp-demo`（Spring Boot 2.7.18 + Maven） |
| 数据库（测试） | H2 内存库 |
| 版权头 | `Copyright 2009-2025 the original author or authors` |

## 附录 B：关键文件索引

| 文件 | 说明 |
|------|------|
| `src/main/java/.../session/Configuration.java` | 核心改动：字段、getter/setter、验证方法 |
| `src/main/java/.../builder/xml/XMLConfigBuilder.java` | XML 设置映射 |
| `src/test/.../submitted/strict_collection/` | 测试目录（6 Java + 4 资源文件） |
| `PR_DESCRIPTION.md` | PR 描述文件 |
| `D:\git\mp-demo\src\main\resources\mapper\GroupMapper.xml` | 演示项目中的 BUG 版 ResultMap |
