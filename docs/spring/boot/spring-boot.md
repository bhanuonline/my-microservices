1. What is auto-configuration in Spring Boot
        
        How it Works
        Spring Boot’s auto-configuration mechanism is powered by:
        
        1: @EnableAutoConfiguration annotation (included in @SpringBootApplication)
        2: spring.factories files packaged in Spring Boot’s auto-configuration modules
        3: Conditional annotations such as:
            @ConditionalOnClass — configures beans only if certain classes are on the classpath
            @ConditionalOnMissingBean — configures only if a bean of that type isn’t already defined
            @ConditionalOnProperty — configures based on specific property values
        When the application starts:
        
        1:Spring Boot checks the dependencies in the classpath.
        2:Reads the META-INF/spring.factories file for available auto-configuration classes.
        3:Loads these classes as configuration, but applies them conditionally to avoid interfering with custom configurations.

        @SpringBootApplication — wraps:
            @Configuration (Java-based config)
            @EnableAutoConfiguration (turns on auto-configuration)
            @ComponentScan (scans for Spring components)

        What is Classpath Content in Java/Spring?
        In Java, the classpath is the list of locations (directories, JARs) where the JVM looks for classes and resources.

        When you declare dependencies in Maven or Gradle, their JAR files are added to the classpath at runtime, meaning all classes in those JARs become available to your application
        EX:
        <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
       </dependency>
        This brings in:
        Spring MVC
        Jackson JSON
        Embedded Tomcat server
        These classes are now present in the classpath during application startup.


                Conditional Annotations Used
                Annotation	                                                    Purpose
                @ConditionalOnClass	                                            Load config only if class exists in classpath
                @ConditionalOnMissingBean	                                    Don’t override user beans
                @ConditionalOnBean	                                            Apply config only if specific bean exists
                @ConditionalOnProperty	                                        Toggle based on property value
                @ConditionalOnWebApplication / @ConditionalOnNotWebApplication	For web/non-web apps
                @ConditionalOnResource	                                        Require a file/resource in classpath

2. How Overriding Auto‑Configured Beans?

         @Configuration
         public class MyConfig {

         @Bean
         public RestTemplate restTemplate(RestTemplateBuilder builder) {
         return builder
         .setConnectTimeout(Duration.ofSeconds(3))
         .setReadTimeout(Duration.ofSeconds(5))
         .build();
         }
         }
         Here Boot won't create its own RestTemplate because you provided one.

3. Using Profiles for Environment-Specific Config

          Different configs by profile for multiple environments
          Spring profiles let you load different sets of properties depending on the environment (dev, prod, test).

          Files:
   
         application-dev.properties
         application-prod.properties
         spring.profiles.active=dev
         java -jar app.jar --spring.profiles.active=prod


Q :How to bind properties to Java objects using @ConfigurationProperties

      It tells Spring to map a group of related properties into a strongly-typed Java object automatically.
      Instead of manually calling env.getProperty("..."), you just inject your config bean.

      Restriction
      A map's contents are bound only from the active profile and defaults.
      If no profile is active, Spring loads only application.properties

      Works only on beans managed by Spring (@Component or registered with @EnableConfigurationProperties).

      Spring Boot normalizes property keys to lowercase when binding from .properties.
      Spring Boot ignores case, treats dots as hierarchy, and converts hyphens/underscores to camelCase when binding to Java fields

      When multiple active profiles exist:
         Spring loads application.yml first (default values).
            Then loads application-staging.yml.
            Then loads application-test.yml.
            If the same key appears in multiple profiles, the last one wins.

   
   

---

## 4. How does auto-configuration work? (Deep dive with diagrams)

> Note: `META-INF/spring.factories` was the old (Boot 2.x) registration file.
> Since Boot 2.7 / 3.x, auto-configurations are listed in
> `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.

### 4.1 Big picture – what happens at startup

```
 SpringApplication.run(App.class)
            │
            ▼
 ┌──────────────────────────────┐
 │ @SpringBootApplication       │
 │   ├─ @Configuration          │
 │   ├─ @ComponentScan ─────────┼──► (1) YOUR beans are registered FIRST
 │   └─ @EnableAutoConfiguration│        (@Component, @Service, @Bean in your @Configuration)
 └──────────────┬───────────────┘
                │ @Import(AutoConfigurationImportSelector)   ◄── a *Deferred* import selector:
                ▼                                                 runs AFTER your config is processed
 ┌────────────────────────────────────────────────────────────┐
 │ (2) Load candidates from every JAR on the classpath:       │
 │     META-INF/spring/...AutoConfiguration.imports           │
 │     e.g. DataSourceAutoConfiguration, JacksonAutoConfig,   │
 │          WebMvcAutoConfiguration, RedisAutoConfig ... (~150)│
 └──────────────┬─────────────────────────────────────────────┘
                ▼
 ┌────────────────────────────────────────────────────────────┐
 │ (3) Remove exclusions                                      │
 │     @SpringBootApplication(exclude = ...)                  │
 │     spring.autoconfigure.exclude=...                       │
 └──────────────┬─────────────────────────────────────────────┘
                ▼
 ┌────────────────────────────────────────────────────────────┐
 │ (4) Fast filter: @ConditionalOnClass / OnBean / OnWebApp   │
 │     (pre-computed metadata, no class loading)              │
 │     Mongo driver not on classpath? → MongoAutoConfig dropped│
 └──────────────┬─────────────────────────────────────────────┘
                ▼
 ┌────────────────────────────────────────────────────────────┐
 │ (5) Sort: @AutoConfiguration(before=..., after=...)        │
 │     e.g. JdbcTemplateAutoConfig runs after DataSourceAuto  │
 └──────────────┬─────────────────────────────────────────────┘
                ▼
 ┌────────────────────────────────────────────────────────────┐
 │ (6) For each remaining class: evaluate ALL conditions on   │
 │     class + each @Bean method → register bean definition   │
 │     only if every condition matches                        │
 └──────────────┬─────────────────────────────────────────────┘
                ▼
 (7) Bean definitions → instantiated → dependencies injected → app ready
```

**Key idea:** your configuration is processed first, auto-configuration second.
That is why `@ConditionalOnMissingBean` works — by the time Boot asks
"does a `DataSource` bean exist?", your own `@Bean DataSource` is already registered.

### 4.2 Decision for a single auto-configured bean

```
              Is the class on the classpath?          (@ConditionalOnClass)
                 │ no ─────────────────────────► SKIP whole auto-config
                 │ yes
                 ▼
              Is required property set / enabled?     (@ConditionalOnProperty)
                 │ no ─────────────────────────► SKIP
                 │ yes
                 ▼
              Did the user already define this bean?  (@ConditionalOnMissingBean)
                 │ yes ────────────────────────► SKIP  (user wins, "back off")
                 │ no
                 ▼
              CREATE the default bean
```

### 4.3 Real example – how DataSource gets created (simplified)

```java
@AutoConfiguration(before = SqlInitializationAutoConfiguration.class)
@ConditionalOnClass({ DataSource.class, EmbeddedDatabaseType.class }) // spring-jdbc on classpath?
@EnableConfigurationProperties(DataSourceProperties.class)            // binds spring.datasource.*
public class DataSourceAutoConfiguration {

    @Configuration
    @ConditionalOnMissingBean(DataSource.class)         // back off if user defined one
    @ConditionalOnClass(HikariDataSource.class)         // HikariCP on classpath?
    static class Hikari {
        @Bean
        @ConfigurationProperties("spring.datasource.hikari")
        HikariDataSource dataSource(DataSourceProperties props) {
            return props.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        }
    }
}
```

What you did → what Boot does:

| You added                                           | Result                                          |
|-----------------------------------------------------|-------------------------------------------------|
| `spring-boot-starter-data-jpa` + `spring.datasource.url` | Hikari `DataSource` auto-created            |
| Nothing JDBC-related                                | `DataSourceAutoConfiguration` skipped (OnClass)  |
| Your own `@Bean DataSource`                         | Boot backs off (OnMissingBean)                   |
| starter added but **no url** and no H2 on classpath | **Startup failure** – see section 5              |

### 4.4 Example – write your own auto-configuration (custom starter)

Useful in microservices: a shared `common-starter` that every service gets for free
(e.g. an audit client, a tracing filter, a standard `RestClient`).

```java
// 1) Properties
@ConfigurationProperties(prefix = "audit")
public record AuditProperties(boolean enabled, String endpoint) {}

// 2) The auto-configuration
@AutoConfiguration
@ConditionalOnClass(RestClient.class)
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(AuditProperties.class)
public class AuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean            // a service can override with its own AuditClient
    public AuditClient auditClient(AuditProperties props, RestClient.Builder builder) {
        return new AuditClient(builder.baseUrl(props.endpoint()).build());
    }
}
```

```
# 3) Register it:  src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
com.mycompany.common.audit.AuditAutoConfiguration
```

```yaml
# 4) In order-service application.yml
audit:
  enabled: true
  endpoint: http://audit-service:8080
```

Now `order-service` just adds the dependency and can `@Autowired AuditClient` — no `@Bean` needed.
Set `audit.enabled=false` → bean disappears. Define your own `AuditClient` → Boot's one backs off.

**Test it** with `ApplicationContextRunner` (fast, no full app start):

```java
class AuditAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(AuditAutoConfiguration.class, RestClientAutoConfiguration.class));

    @Test void createsClientByDefault() {
        runner.withPropertyValues("audit.endpoint=http://x")
              .run(ctx -> assertThat(ctx).hasSingleBean(AuditClient.class));
    }

    @Test void backsOffWhenDisabled() {
        runner.withPropertyValues("audit.enabled=false")
              .run(ctx -> assertThat(ctx).doesNotHaveBean(AuditClient.class));
    }
}
```

### 4.5 How to SEE what auto-configuration decided

| Tool                                   | How                                                         |
|----------------------------------------|-------------------------------------------------------------|
| Conditions Evaluation Report           | run with `--debug` or `debug=true` in properties            |
| Actuator                               | `GET /actuator/conditions` (expose `conditions` endpoint)    |
| All beans in context                   | `GET /actuator/beans`                                       |
| Where a property value came from       | `GET /actuator/env/spring.datasource.url`                   |

Sample `--debug` output:

```
============================
CONDITIONS EVALUATION REPORT
============================

Positive matches:
-----------------
   DataSourceAutoConfiguration matched:
      - @ConditionalOnClass found required classes 'javax.sql.DataSource', ... (OnClassCondition)

Negative matches:
-----------------
   MongoAutoConfiguration:
      Did not match:
         - @ConditionalOnClass did not find required class 'com.mongodb.client.MongoClient' (OnClassCondition)

   DataSourceAutoConfiguration.Hikari:
      Did not match:
         - @ConditionalOnMissingBean (types: javax.sql.DataSource) found beans 'myDataSource' (OnBeanCondition)
```

Read it as: **Positive** = "why this bean exists", **Negative** = "why this bean does NOT exist".


---

## 5. How do you troubleshoot bean creation failures?

### 5.1 Where in the lifecycle can it fail?

```
  ┌───────────────────┐   ┌──────────────────┐   ┌──────────────────┐   ┌──────────────────┐   ┌───────────┐
  │ 1. Bean definition│──►│ 2. Instantiate   │──►│ 3. Inject deps   │──►│ 4. Init          │──►│ 5. Ready  │
  │   (scan + auto-   │   │  (constructor)   │   │  (@Autowired,    │   │ (@PostConstruct, │   │           │
  │    config)        │   │                  │   │   @Value, props) │   │  afterProperties)│   │           │
  └────────┬──────────┘   └────────┬─────────┘   └────────┬─────────┘   └────────┬─────────┘   └───────────┘
           │                       │                      │                      │
   ✗ condition not met     ✗ constructor throws   ✗ NoSuchBeanDefinition  ✗ init method throws
   ✗ class not scanned     ✗ ClassNotFound /      ✗ NoUniqueBeanDefinition  (e.g. DB unreachable,
   ✗ BeanDefinition-         NoSuchMethodError      ✗ Circular reference      Kafka topic missing)
     OverrideException       (version mismatch)   ✗ Failed to bind props
```

### 5.2 Step 1 – read the error the right way

Spring wraps exceptions in layers. **Scroll to the LAST `Caused by:`** — that is the real cause.

```
org.springframework.beans.factory.UnsatisfiedDependencyException:
  Error creating bean with name 'orderController' ...                     ← symptom
  Caused by: UnsatisfiedDependencyException: Error creating bean 'orderService' ...
    Caused by: BeanCreationException: Error creating bean 'paymentClient' ...
      Caused by: IllegalArgumentException: URI is not absolute: ${payment.url}   ← ROOT CAUSE
```

The chain also tells you the **dependency path** (`orderController → orderService → paymentClient`).

Also look for Boot's **FailureAnalyzer** block — it often gives the fix directly:

```
***************************
APPLICATION FAILED TO START
***************************
Description:
...
Action:
...
```

### 5.3 Troubleshooting flow

```
                     Bean creation failed
                             │
                 Find the LAST "Caused by:"
                             │
     ┌───────────────┬───────┴────────┬──────────────────┬────────────────────┐
     ▼               ▼                ▼                  ▼                    ▼
 NoSuchBean      NoUniqueBean     Circular ref     Exception in ctor/   ClassNotFound /
 Definition      Definition       (cycle box)      @PostConstruct /     NoSuchMethodError
     │               │                │            property binding          │
     ▼               ▼                ▼                  ▼                    ▼
 Is the class    Add @Primary or  Redesign: extract  Fix config value /   mvn dependency:tree
 scanned?        @Qualifier, or   3rd bean, use      env var / profile;   → version conflict;
 Is auto-config  remove the       events, or @Lazy   check external        align via Boot BOM,
 condition met?  duplicate        on one injection   system reachable      don't pin versions
 (--debug)       @Bean            point
```

### 5.4 Common failures – with example and fix

#### A) `NoSuchBeanDefinitionException` – "required a bean ... that could not be found"

```
Description:
Parameter 0 of constructor in com.example.order.OrderService required a bean of type
'com.example.payment.PaymentClient' that could not be found.
```

Causes & checks:

```
 com.example.order.OrderApplication   ◄── @SpringBootApplication scans com.example.order.**
 com.example.order.service.OrderService     ✔ scanned
 com.example.payment.PaymentClient          ✘ NOT scanned (sibling package!)
```

| Cause                                          | Fix                                                        |
|------------------------------------------------|------------------------------------------------------------|
| Class outside the scan package                 | Move main class to root package, or `@SpringBootApplication(scanBasePackages = "com.example")` |
| Missing `@Component`/`@Service`                | Add the stereotype annotation or a `@Bean` method          |
| Auto-config condition not met                  | Run `--debug`, find it in **Negative matches**, add the missing dependency/property |
| Bean only in another profile (`@Profile("prod")`) | Activate profile, or provide a default bean            |
| `@ConfigurationProperties` class not registered | Add `@EnableConfigurationProperties(X.class)` or `@ConfigurationPropertiesScan` |

#### B) `NoUniqueBeanDefinitionException` – two candidates

```java
@Bean RestClient paymentRestClient() { ... }
@Bean RestClient inventoryRestClient() { ... }

@Service
class OrderService {
    OrderService(RestClient client) { ... }   // ✘ which one? expected single matching bean but found 2
}
```

Fix:

```java
OrderService(@Qualifier("paymentRestClient") RestClient client) { ... }   // pick explicitly
// or mark one bean @Primary as the default
```

#### C) Circular dependency (prohibited by default since Boot 2.6)

```
The dependencies of some of the beans in the application context form a cycle:
┌─────┐
|  orderService
↑     ↓
|  paymentService
└─────┘
```

```
   OrderService ──needs──► PaymentService
        ▲                        │
        └────────needs───────────┘        ✘ neither can be constructed first
```

Fix (best → worst):
1. **Redesign** – extract the shared logic into a third bean both depend on.
2. Use **events** (`ApplicationEventPublisher`) so one side doesn't call the other directly.
3. `@Lazy` on one constructor parameter (injects a proxy, breaks the cycle).
4. ~~`spring.main.allow-circular-references=true`~~ – hides the design problem; avoid.

#### D) Auto-config failure – `Failed to configure a DataSource`

```
Description:
Failed to configure a DataSource: 'url' attribute is not specified and no embedded datasource could be configured.
Reason: Failed to determine a suitable driver class
Action:
  If you have database settings to be loaded from a particular profile you may need to activate it
  (no profiles are currently active).
```

Why: `spring-boot-starter-data-jpa` is on the classpath → `DataSourceAutoConfiguration` matches →
but there's no URL and no H2. Fixes:
- Set `spring.datasource.url` (check the right **profile** is active — the message hints at this).
- Service doesn't need a DB? remove the starter, or
  `@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)`.

#### E) Exception inside the bean (constructor / `@PostConstruct` / property binding)

```
BeanCreationException: Error creating bean with name 'kafkaConsumerConfig':
  Invocation of init method failed; nested exception is ... Unable to resolve placeholder 'kafka.topic'
```
Fix: the property is missing for the active profile / env var not set. Verify with
`/actuator/env/kafka.topic`. Prefer `@ConfigurationProperties` + `@Validated` so you get a
clear "Binding to target ... failed" message with the exact property name.

#### F) `ClassNotFoundException` / `NoSuchMethodError` during bean creation

Almost always a **dependency version conflict** (e.g. you pinned an old Jackson or Hibernate
version that doesn't match your Boot version).

```bash
mvn dependency:tree -Dincludes=com.fasterxml.jackson.core
./gradlew dependencyInsight --dependency jackson-databind
```
Fix: remove the explicit version and let the Spring Boot BOM manage it.

#### G) `BeanDefinitionOverrideException`

Two beans with the **same name** (e.g. two `@Bean objectMapper()` methods in different configs).
Rename one, or (last resort) `spring.main.allow-bean-definition-overriding=true`.

### 5.5 Troubleshooting toolkit (cheat sheet)

```properties
# see which auto-configs matched / didn't
debug=true

# deeper logs for auto-config & bean creation
logging.level.org.springframework.boot.autoconfigure=DEBUG
logging.level.org.springframework.beans.factory=DEBUG

# actuator endpoints for a running app
management.endpoints.web.exposure.include=health,beans,conditions,env,configprops,startup
```

| Question                                   | Where to look                                   |
|--------------------------------------------|-------------------------------------------------|
| Why wasn't bean X created?                 | `--debug` → Negative matches / `/actuator/conditions` |
| Which bean of type X exists & who made it? | `/actuator/beans`                               |
| What value did property Y resolve to?      | `/actuator/env/Y`, `/actuator/configprops`      |
| Which bean is slow to start?               | `/actuator/startup` (with `BufferingApplicationStartup`) |
| Which JAR brought class Z?                 | `mvn dependency:tree`                           |
| Reproduce an auto-config issue in isolation| `ApplicationContextRunner` test (see 4.4)       |

**Interview one-liner:**
Auto-configuration = Boot loads a list of `@AutoConfiguration` classes from the classpath *after*
your own beans are registered, and each one creates beans only when its `@Conditional...` checks
pass — so it adapts to your dependencies and backs off when you define your own. To troubleshoot
bean failures, read the last `Caused by`, follow the FailureAnalyzer's Action, and use the
`--debug` conditions report / actuator `conditions` & `beans` endpoints to see why a bean was or
wasn't created.
