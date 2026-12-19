# Servlets — Deep Dive + How Spring Boot Uses Them

Spring MVC, Spring Boot REST controllers, Spring Security filters and Hybris storefronts all run on top of the **Servlet API**.
If you understand servlets, you understand what happens before your `@RestController` method runs.

> Your earlier keywords: `ServletContextInitializer`, `ServletContextInitializerBeans` → see **section 9.3**.

---

## 1. What Is a Servlet?

A **Java class that handles HTTP requests and returns responses**, running inside a **Servlet container**
(Tomcat, Jetty, Undertow).

```
Browser / client
     │  HTTP request
     ▼
┌──────────────── Servlet Container (Tomcat) ─────────────────┐
│  Connector (port 8080) → thread pool picks a thread           │
│        │                                                       │
│  Filter chain  →  Servlet (e.g. DispatcherServlet)  →  service │
│        ▲                                   │                   │
│        └──────────── HttpServletResponse ◄─┘                   │
└────────────────────────────────────────────────────────────────┘
```

The **container** does the hard work: sockets, HTTP parsing, threads, the servlet lifecycle, sessions, security hooks.
You write the business logic.

Package: `jakarta.servlet.*` (Jakarta EE 9+, used by Spring Boot 3). It was `javax.servlet.*` before.

---

## 2. Servlet Lifecycle ⭐

```java
@WebServlet("/hello")
public class HelloServlet extends HttpServlet {

    @Override
    public void init() throws ServletException {           // 1. ONCE, on first request (or at startup)
        // load config, open resources
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String name = req.getParameter("name");            // 2. on EVERY request (via service())
        resp.setContentType("text/plain");
        resp.getWriter().write("Hello " + name);
    }

    @Override
    public void destroy() { }                              // 3. ONCE, on shutdown / undeploy
}
```

| Phase | Method | How often |
|---|---|---|
| Load + instantiate | constructor | Once |
| Initialize | `init(ServletConfig)` | Once |
| Handle requests | `service()` → `doGet` / `doPost` / `doPut` / `doDelete`... | Every request |
| Destroy | `destroy()` | Once |

- **Lazy by default**: created on the first request. `load-on-startup` / `@WebServlet(loadOnStartup = 1)` creates it at startup (Spring's `DispatcherServlet` does this).
- `service()` in `HttpServlet` looks at the HTTP method and calls the matching `doXxx`.

---

## 3. Threading Model ⭐ (most important interview point)

- The container creates **ONE instance** of each servlet.
- **Each request runs on a separate thread** from the container's pool (Tomcat default: `server.tomcat.threads.max=200`).
- So **many threads call the same servlet object at the same time** → **servlets are NOT thread-safe by default.**

```java
public class CounterServlet extends HttpServlet {
    private int count = 0;                       // ❌ shared by all requests: race condition

    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        int local = 0;                           // ✅ local variable: each thread has its own stack
        count++;                                 // ❌ lost updates
    }
}
```

**Rules:**
- Don't keep request data in instance fields. Use local variables or request attributes.
- Shared state must be thread-safe (`AtomicInteger`, `ConcurrentHashMap`), or better, have no shared state.
- The same rule applies to **Spring singleton beans** (controllers, services). This is the same idea in another place.
- `SingleThreadModel` (an old interface that made each servlet single-threaded) was deprecated and then removed.

**Thread-per-request limits:** with 200 threads and slow downstream calls, the pool runs out. Solutions: async servlets (section 8), WebFlux, or **virtual threads** (`spring.threads.virtual.enabled=true` on Java 21+).

---

## 4. Request, Response & Scopes

| Object | Scope / lifetime | Get it via | Use for |
|---|---|---|---|
| `HttpServletRequest` | One request | parameter | Parameters, headers, body, attributes |
| `HttpSession` | One user, across requests (until timeout/invalidate) | `req.getSession()` | Login user, cart |
| `ServletContext` | Whole web app (one per app) | `getServletContext()` | App-wide config, shared resources |
| `ServletConfig` | One servlet | `getServletConfig()` | That servlet's init params |

```java
req.getParameter("id");           // query string or form field
req.getHeader("Authorization");
req.getInputStream();             // raw body (JSON)
req.setAttribute("user", u);      // passes data along a forward
resp.setStatus(201);
resp.setHeader("Location", "/orders/1");
```

**`getSession()` vs `getSession(false)`:** the first creates a session if none exists; `false` returns `null` instead. Use `false` in REST APIs so you don't create sessions by accident.

---

## 5. Forward vs Redirect ⭐

| | `forward` (RequestDispatcher) | `sendRedirect` |
|---|---|---|
| Where | Server side, inside the same app | Client side: browser gets **302** + `Location` header |
| Round trips | 1 | 2 |
| URL in browser | Doesn't change | Changes |
| Request attributes | Kept (same request) | Lost (new request) |
| Can go to another domain | No | Yes |
| Use | MVC: controller → JSP view | After a POST (**Post-Redirect-Get**, stops double submit on refresh), login redirects |

```java
req.getRequestDispatcher("/WEB-INF/views/order.jsp").forward(req, resp);
resp.sendRedirect("/orders/123");
```
`include()` = add another resource's output into the current response.

---

## 6. Filters ⭐

A **Filter** runs **before and after** the servlet. It's the "chain of responsibility" pattern.

```java
@WebFilter("/*")
public class LoggingFilter implements Filter {
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        long start = System.currentTimeMillis();
        HttpServletRequest http = (HttpServletRequest) req;
        MDC.put("traceId", Optional.ofNullable(http.getHeader("X-Trace-Id")).orElse(UUID.randomUUID().toString()));
        try {
            chain.doFilter(req, res);            // pass on. If you DON'T call it, the request stops here (e.g. 401)
        } finally {
            log.info("{} {} took {} ms", http.getMethod(), http.getRequestURI(), System.currentTimeMillis() - start);
            MDC.clear();                          // pool threads are reused: always clean up
        }
    }
}
```

Typical uses: **authentication** (Spring Security is a chain of filters), CORS, logging/trace IDs, compression, request/response wrapping, rate limiting.

### Filter vs Spring `HandlerInterceptor` vs AOP
| | Servlet Filter | HandlerInterceptor | AOP aspect |
|---|---|---|---|
| Layer | Servlet container, before `DispatcherServlet` | Inside Spring MVC, around the controller | Around any Spring bean method |
| Knows the handler/controller? | ❌ | ✅ (`HandlerMethod`) | ✅ (method + args) |
| Sees static resources / all URLs? | ✅ | Only Spring-mapped ones | ❌ |
| Use | Security, CORS, logging, encoding | Auth checks per controller, locale, model data | Transactions, caching, metrics on services |

Order: **Filter → DispatcherServlet → Interceptor.preHandle → Controller → postHandle → View → afterCompletion → Filter (after `chain.doFilter`)**.

---

## 7. Listeners

They react to lifecycle **events**:
| Listener | Event |
|---|---|
| `ServletContextListener` | App start / stop (`contextInitialized`, `contextDestroyed`) |
| `HttpSessionListener` | Session created / destroyed (count active users) |
| `ServletRequestListener` | Request start / end |
| `HttpSessionAttributeListener` | Attribute added/removed in a session |

Classic Spring (before Boot) started its root context with `ContextLoaderListener`, a `ServletContextListener`.

---

## 8. Async Servlets (Servlet 3.0)

Free the container thread while waiting on slow I/O:
```java
@WebServlet(urlPatterns = "/report", asyncSupported = true)
public class ReportServlet extends HttpServlet {
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        AsyncContext ctx = req.startAsync();
        CompletableFuture.supplyAsync(this::buildReport, executor)
            .thenAccept(report -> {
                try { ctx.getResponse().getWriter().write(report); }
                catch (IOException e) { /* log */ }
                finally { ctx.complete(); }
            });
    }   // the Tomcat thread goes back to the pool right away
}
```
In Spring MVC, returning `Callable`, `DeferredResult`, `CompletableFuture` or `SseEmitter` from a controller uses this under the hood.

---

## 9. How Spring Boot Uses Servlets ⭐

### 9.1 The front controller: `DispatcherServlet`
Spring MVC has **one servlet** for everything, mapped to `/`.

```
Request → Filters (Security, CORS...) → DispatcherServlet
   → HandlerMapping (find the @RequestMapping method)
   → HandlerAdapter (resolve args: @RequestBody via HttpMessageConverter/Jackson, @PathVariable...)
   → Interceptors preHandle
   → Controller method
   → return value → HttpMessageConverter (object → JSON)  or  ViewResolver (JSP/Thymeleaf)
   → HandlerExceptionResolver (@ControllerAdvice) if it throws
→ Response
```

### 9.2 Old way vs Spring Boot way

| Old (WAR on external Tomcat) | Spring Boot (executable JAR) |
|---|---|
| `web.xml` declares servlets, filters, listeners | No `web.xml` |
| Container starts → starts Spring | **Spring starts → starts an embedded Tomcat** |
| Container scans `@WebServlet` / `ServletContainerInitializer` (SPI) | Boot registers servlets/filters itself **as Spring beans** |

### 9.3 `ServletContextInitializer` & `ServletContextInitializerBeans`

**Problem:** with embedded Tomcat, Boot deliberately does **not** use the container's standard `ServletContainerInitializer` / `@WebServlet` scanning (to avoid classpath surprises). So how do servlets and filters get registered?

**Answer:**
- **`ServletContextInitializer`** (Spring Boot interface): `void onStartup(ServletContext ctx)`. Any bean of this type gets a chance to configure the `ServletContext` at startup: add servlets, filters, listeners.
  - `ServletRegistrationBean`, `FilterRegistrationBean`, `ServletListenerRegistrationBean` and `DelegatingFilterProxyRegistrationBean` all implement it.
  - `DispatcherServletRegistrationBean` is how the `DispatcherServlet` itself is registered (auto-configured by `DispatcherServletAutoConfiguration`).
- **`ServletContextInitializerBeans`** (Boot internal class): a **collection** that, at startup, finds
  1. all `ServletContextInitializer` beans in the context, **and**
  2. any plain `Servlet`, `Filter`, `EventListener` beans, which it **wraps in registration beans automatically** (default mapping `/*` for filters),

  then **sorts them by `@Order` / `Ordered`** and calls each one's `onStartup()`.
- Who calls it: `ServletWebServerApplicationContext` → when it creates the embedded web server (`createWebServer()`) → `selfInitialize(servletContext)` → loops over `getServletContextInitializerBeans()`.

```
SpringApplication.run()
 └─ ServletWebServerApplicationContext.onRefresh()
     └─ createWebServer()  → TomcatServletWebServerFactory.getWebServer(selfInitialize)
         └─ Tomcat starts → selfInitialize(ServletContext)
             └─ new ServletContextInitializerBeans(beanFactory)   // collect + sort
                 └─ for each: initializer.onStartup(servletContext) // register DispatcherServlet, filters...
```

### 9.4 Registering your own servlet/filter in Boot

```java
// Option 1: just a @Component Filter → auto-registered for /* (via ServletContextInitializerBeans)
@Component
@Order(1)
public class TraceIdFilter extends OncePerRequestFilter {      // Spring helper: runs once per request
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(req, res);
    }
}

// Option 2: full control (URL patterns, order, enable/disable)
@Bean
public FilterRegistrationBean<TraceIdFilter> traceFilter() {
    FilterRegistrationBean<TraceIdFilter> reg = new FilterRegistrationBean<>(new TraceIdFilter());
    reg.addUrlPatterns("/api/*");
    reg.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return reg;
}

@Bean
public ServletRegistrationBean<HelloServlet> helloServlet() {
    return new ServletRegistrationBean<>(new HelloServlet(), "/legacy/hello");
}

// Option 3: classic @WebServlet/@WebFilter scanning
@ServletComponentScan    // on the @SpringBootApplication class
```

**Trap:** a filter declared as `@Component` **and** added to Spring Security's chain runs **twice**. Turn off the auto-registration with `FilterRegistrationBean#setEnabled(false)`.

### 9.5 Spring Security is a filter
`DelegatingFilterProxy` (a real servlet filter, registered via `DelegatingFilterProxyRegistrationBean`) → hands off to the Spring bean `FilterChainProxy` → your `SecurityFilterChain`(s) (`UsernamePasswordAuthenticationFilter`, `BearerTokenAuthenticationFilter`, `AuthorizationFilter`...).
That's how a plain servlet filter can use Spring beans.

---

## 10. Sessions & Cookies (quick)

- Session id goes in the `JSESSIONID` cookie (or URL rewriting if cookies are off).
- Session data lives **in server memory** → a problem when you scale out → use **sticky sessions** or **Spring Session (Redis)**, or go **stateless with JWT** (common in microservices).
- Secure cookies: `HttpOnly` (JavaScript can't read it), `Secure` (HTTPS only), `SameSite` (CSRF protection).
- `session.invalidate()` on logout; change the session id after login (`req.changeSessionId()`) to stop **session fixation**.

---

## 11. Servlet vs JSP vs Spring MVC vs WebFlux

| | What |
|---|---|
| Servlet | Java code that handles a request (logic) |
| JSP | HTML with Java tags. **Compiled into a servlet** on first use |
| Spring MVC | Framework on top of servlets (one DispatcherServlet + annotations) |
| Spring WebFlux | Reactive and non-blocking; runs on Netty (or Servlet 3.1 async). **Not** thread-per-request |

---

## 12. Interview Quick Answers

- **Is a servlet thread-safe?** No. One instance, many threads. Avoid mutable instance fields.
- **How many servlet instances are there?** One per servlet declaration (per container).
- **Lifecycle?** `init` once → `service`/`doXxx` per request → `destroy` once.
- **`doGet` vs `doPost`?** GET: read, idempotent, data in the URL, cacheable. POST: create/change, data in the body.
- **forward vs redirect?** Server-side, same request, URL unchanged vs client-side 302, new request, URL changes.
- **Filter vs Interceptor?** The filter is in the servlet container (before Spring MVC); the interceptor is inside Spring MVC and knows the controller.
- **What is `DispatcherServlet`?** Spring MVC's front controller: one servlet that routes every request to controllers.
- **How does Spring Boot register servlets without `web.xml`?** `ServletContextInitializer` beans (`ServletRegistrationBean`, `FilterRegistrationBean`), collected and ordered by `ServletContextInitializerBeans` and applied when the embedded Tomcat starts.
- **`ServletContext` vs `ServletConfig`?** App-wide (one per app) vs one per servlet.
- **What is `load-on-startup`?** It creates and initializes the servlet when the app starts instead of on the first request (lower is earlier).
- **`javax` vs `jakarta`?** Same API, renamed package in Jakarta EE 9. Spring Boot 3 / Spring 6 need `jakarta`.
- **What is `OncePerRequestFilter`?** A Spring base filter that runs only once per request, even with forwards and error dispatches.
