|   # | Topic                                | One-line explanation                                                               |
| --: | ------------------------------------ | ---------------------------------------------------------------------------------- |
|   1 | Spring Security                      | Framework that secures Java applications with authentication and authorization.    |
|   2 | Security Architecture                | Overall design of how requests are secured before reaching business logic.         |
|   3 | Servlet Container (Tomcat)           | Receives HTTP requests and invokes the filter chain.                               |
|   4 | Servlet Filter                       | Intercepts HTTP requests before they reach the servlet.                            |
|   5 | DelegatingFilterProxy                | Bridge between Tomcat's filter chain and Spring-managed security beans.            |
|   6 | FilterChainProxy                     | Central Spring Security filter that selects the appropriate security filter chain. |
|   7 | SecurityFilterChain                  | A list of security filters applied to matching requests.                           |
|   8 | VirtualFilterChain                   | Internal chain that executes security filters one after another.                   |
|   9 | Security Filters                     | Individual filters responsible for specific security tasks.                        |
|  10 | SecurityContextHolderFilter          | Loads and stores the `SecurityContext` for the current request.                    |
|  11 | CsrfFilter                           | Protects against Cross-Site Request Forgery attacks.                               |
|  12 | CorsFilter                           | Handles Cross-Origin Resource Sharing rules.                                       |
|  13 | LogoutFilter                         | Processes logout requests and clears authentication.                               |
|  14 | UsernamePasswordAuthenticationFilter | Processes username/password login requests.                                        |
|  15 | BasicAuthenticationFilter            | Processes HTTP Basic Authentication.                                               |
|  16 | BearerTokenAuthenticationFilter      | Validates JWT Bearer tokens.                                                       |
|  17 | AnonymousAuthenticationFilter        | Assigns an anonymous user if no authentication exists.                             |
|  18 | ExceptionTranslationFilter           | Converts security exceptions into HTTP responses.                                  |
|  19 | AuthorizationFilter                  | Checks whether the authenticated user has permission to access a resource.         |
|  20 | DispatcherServlet                    | Entry point of Spring MVC after security checks pass.                              |
|  21 | HandlerMapping                       | Maps a request to a controller method.                                             |
|  22 | Controller                           | Handles the HTTP request.                                                          |
|  23 | Service                              | Contains business logic.                                                           |
|  24 | Repository                           | Accesses the database.                                                             |
|  25 | Authentication                       | Verifies the user's identity.                                                      |
|  26 | Authorization                        | Determines what an authenticated user can access.                                  |
|  27 | Authentication Object                | Represents the current authenticated user and authorities.                         |
|  28 | AuthenticationManager                | Coordinates the authentication process.                                            |
|  29 | ProviderManager                      | Default implementation of `AuthenticationManager`.                                 |
|  30 | AuthenticationProvider               | Performs a specific authentication mechanism.                                      |
|  31 | DaoAuthenticationProvider            | Authenticates users using `UserDetailsService` and `PasswordEncoder`.              |
|  32 | UserDetailsService                   | Loads user information from a data source.                                         |
|  33 | UserDetails                          | Represents user information used during authentication.                            |
|  34 | GrantedAuthority                     | Represents a permission or role.                                                   |
|  35 | PasswordEncoder                      | Hashes and verifies passwords securely.                                            |
|  36 | BCryptPasswordEncoder                | Default password hashing implementation in many applications.                      |
|  37 | SecurityContext                      | Holds authentication information for the current request.                          |
|  38 | SecurityContextHolder                | Stores the `SecurityContext`, usually in a `ThreadLocal`.                          |
|  39 | Principal                            | Represents the logged-in user identity.                                            |
|  40 | Credentials                          | Authentication data such as a password or token.                                   |
|  41 | Authorities                          | Roles or permissions assigned to a user.                                           |
|  42 | Login Success Handler                | Runs custom logic after successful authentication.                                 |
|  43 | Login Failure Handler                | Runs custom logic after failed authentication.                                     |
|  44 | AuthenticationEntryPoint             | Handles unauthenticated access attempts (401).                                     |
|  45 | AccessDeniedHandler                  | Handles authenticated users lacking permission (403).                              |
|  46 | LogoutSuccessHandler                 | Runs custom logic after logout.                                                    |
|  47 | Remember-Me                          | Keeps users logged in across browser sessions.                                     |
|  48 | Session Management                   | Controls HTTP session creation and usage.                                          |
|  49 | Session Fixation Protection          | Prevents session hijacking after login.                                            |
|  50 | Concurrent Session Control           | Limits the number of active sessions per user.                                     |
|  51 | CSRF                                 | Prevents forged state-changing requests.                                           |
|  52 | CORS                                 | Controls which origins can access your APIs.                                       |
|  53 | Form Login                           | Standard HTML form-based authentication.                                           |
|  54 | HTTP Basic Authentication            | Sends credentials in the `Authorization` header.                                   |
|  55 | JWT Authentication                   | Uses signed tokens instead of server-side sessions.                                |
|  56 | OAuth 2.0                            | Delegates authentication to an authorization server.                               |
|  57 | OpenID Connect (OIDC)                | Identity layer built on top of OAuth 2.0.                                          |
|  58 | Resource Server                      | Validates access tokens and protects APIs.                                         |
|  59 | Authorization Server                 | Issues OAuth2 access and refresh tokens.                                           |
|  60 | Method Security                      | Secures methods using annotations like `@PreAuthorize`.                            |
|  61 | @EnableMethodSecurity                | Enables method-level authorization.                                                |
|  62 | @PreAuthorize                        | Checks permissions before method execution.                                        |
|  63 | @PostAuthorize                       | Checks permissions after method execution.                                         |
|  64 | @Secured                             | Restricts access based on roles.                                                   |
|  65 | @RolesAllowed                        | JSR-250 role-based authorization annotation.                                       |
|  66 | Role Hierarchy                       | Allows one role to inherit another role's permissions.                             |
|  67 | RequestMatcher                       | Determines which requests a security rule applies to.                              |
|  68 | authorizeHttpRequests()              | Configures URL-based authorization rules.                                          |
|  69 | permitAll()                          | Allows access without authentication.                                              |
|  70 | authenticated()                      | Requires an authenticated user.                                                    |
|  71 | hasRole()                            | Requires a specific role.                                                          |
|  72 | hasAuthority()                       | Requires a specific authority.                                                     |
|  73 | SecurityFilterChain Bean             | Defines the application's security configuration.                                  |
|  74 | HttpSecurity                         | Fluent API used to configure Spring Security.                                      |
|  75 | addFilterBefore()                    | Inserts a custom filter before another filter.                                     |
|  76 | addFilterAfter()                     | Inserts a custom filter after another filter.                                      |
|  77 | addFilterAt()                        | Replaces a filter at a specific position.                                          |
|  78 | OncePerRequestFilter                 | Base class for filters that execute once per request.                              |
|  79 | Custom AuthenticationProvider        | Adds a custom authentication mechanism.                                            |
|  80 | Custom UserDetailsService            | Loads users from a custom data source.                                             |
|  81 | Custom PasswordEncoder               | Uses a custom password hashing algorithm.                                          |
|  82 | Custom Filter                        | Adds application-specific security logic.                                          |
|  83 | Account Locking                      | Prevents login after repeated failed attempts.                                     |
|  84 | AuthenticationFailureHandler         | Increments failed login attempts or logs failures.                                 |
|  85 | AuthenticationSuccessHandler         | Resets failed attempts after successful login.                                     |
|  86 | SecurityException                    | Base class for security-related exceptions.                                        |
|  87 | BadCredentialsException              | Indicates invalid username or password.                                            |
|  88 | LockedException                      | Indicates the account is locked.                                                   |
|  89 | DisabledException                    | Indicates the account is disabled.                                                 |
|  90 | AccountExpiredException              | Indicates the account has expired.                                                 |
|  91 | CredentialsExpiredException          | Indicates the password has expired.                                                |
|  92 | AccessDeniedException                | Indicates insufficient permissions.                                                |
|  93 | Security Auto Configuration          | Spring Boot automatically configures common security beans.                        |
|  94 | Default Login Page                   | Built-in login page generated by Spring Security.                                  |
|  95 | Default User                         | Temporary user created by Spring Boot if none is configured.                       |
|  96 | ThreadLocal                          | Stores authentication data for the current thread.                                 |
|  97 | SecurityContextRepository            | Persists and retrieves the `SecurityContext`.                                      |
|  98 | RequestCache                         | Saves the original request before redirecting to login.                            |
|  99 | SavedRequest                         | Stores the request to replay after successful login.                               |
| 100 | Testing Support                      | Provides annotations and utilities for testing secured applications.               |
