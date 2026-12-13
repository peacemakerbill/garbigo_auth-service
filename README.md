<p align="center">
  <img src="docs/assets/banner.svg" width="100%" alt="Garbigo Auth Service: accounts, tokens, roles and collector applications"/>
</p>

<div align="center">

[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot 4.x](https://img.shields.io/badge/Spring_Boot-4.x-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring Security JWT](https://img.shields.io/badge/Spring_Security-JWT-6DB33F?style=for-the-badge&logo=springsecurity&logoColor=white)](#security-highlights)
[![MongoDB Spring Data](https://img.shields.io/badge/MongoDB-Spring_Data-47A248?style=for-the-badge&logo=mongodb&logoColor=white)](https://www.mongodb.com)
[![Redis revocation](https://img.shields.io/badge/Redis-revocation-DC382D?style=for-the-badge&logo=redis&logoColor=white)](https://redis.io)

![RabbitMQ events](https://img.shields.io/badge/RabbitMQ-events-FF6600?style=flat-square&logo=rabbitmq&logoColor=white)
![Cloudinary pictures](https://img.shields.io/badge/Cloudinary-pictures-3448C5?style=flat-square&logo=cloudinary&logoColor=white)
![OAuth Google, Facebook, GitHub](https://img.shields.io/badge/OAuth-Google,_Facebook,_GitHub-0A3B30?style=flat-square&logo=oauth&logoColor=white)
![Maven wrapper](https://img.shields.io/badge/Maven-wrapper-C71A36?style=flat-square&logo=apachemaven&logoColor=white)
[![Postman collection](https://img.shields.io/badge/Postman-collection-FF6C37?style=flat-square&logo=postman&logoColor=white)](#console-and-postman)
![Port 8080](https://img.shields.io/badge/Port-8080-D9962B?style=flat-square)
[![Last commit](https://img.shields.io/github/last-commit/peacemakerbill/garbigo_auth-service?style=flat-square&color=0C7A5B)](https://github.com/peacemakerbill/garbigo_auth-service/commits/main)
[![Issues](https://img.shields.io/github/issues/peacemakerbill/garbigo_auth-service?style=flat-square&color=0C7A5B)](https://github.com/peacemakerbill/garbigo_auth-service/issues)
[![Stars](https://img.shields.io/github/stars/peacemakerbill/garbigo_auth-service?style=flat-square&color=0C7A5B)](https://github.com/peacemakerbill/garbigo_auth-service/stargazers)

**[Quick start](#quick-start)** &nbsp;|&nbsp; **[Platform](#at-a-glance)** &nbsp;|&nbsp; **[Features](#features)** &nbsp;|&nbsp; **[API](#api-reference)** &nbsp;|&nbsp; **[Security](#account-security)** &nbsp;|&nbsp; **[Social login](#social-login-setup)** &nbsp;|&nbsp; **[Configuration](#environment-variables)** &nbsp;|&nbsp; **[Troubleshooting](#troubleshooting)**

</div>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

**Garbigo Auth Service** answers one question for the whole Garbigo smart waste platform: who is this? It owns sign up and sign in with email or Google, Facebook and GitHub, email verification and password recovery, profiles and roles, the social layer of follows, likes and reviews, and the application process that turns a client into a verified collector. It issues the JWTs that every other Garbigo service trusts, and it is the only place that stores accounts. It is a Spring Boot service on port **8080**.

<img src="docs/assets/platform.svg" width="100%" alt="The Garbigo platform: the Flutter app talks to the auth, collection, messenger, wallet and C2B services. This service is highlighted."/>

<a id="at-a-glance"></a>

## <img src="docs/assets/icons/target.svg" width="30" height="30" align="top" alt=""/> At a glance

| | |
|---|---|
| **Service** | `garbigo_auth-service` |
| **Port** | `8080`. Console at `/console/`, health at `/health` |
| **Stack** | Java 21, Spring Boot 4.2, Spring Security, Spring Data MongoDB and Redis, Redisson, Spring AMQP, Thymeleaf |
| **Data** | MongoDB database `garbigo_auth`. Redis for the token denylist, live location and rate limits |
| **Issues** | HS256 JWTs with `sub` (username), `userId`, `jti`, `iat`, `exp`. The `JWT_SECRET` is shared with every other service |
| **Roles** | `CLIENT`, `COLLECTOR`, `ADMIN`, `OPERATIONS`, `FINANCE`, `SUPPORT` |
| **Used by** | `garbigo_flutter_frontend`, and `garbigo-collection-service`, `garbigo-messenger-service`, `garbigo-wallet-service` through the directory and internal endpoints |
| **Needs** | MongoDB, Redis, RabbitMQ, SMTP, Cloudinary |


<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="quick-start"></a>

## <img src="docs/assets/icons/rocket.svg" width="30" height="30" align="top" alt=""/> Quick start

<img src="docs/assets/quickstart.svg" width="100%" alt="Three steps: clone, configure, run"/>

### What you need

| Tool | Version | Check with |
|---|---|---|
| Java | 21 or newer | `java -version` |
| Maven | the wrapper `./mvnw` is included | `./mvnw -v` |
| MongoDB | 6 or newer | `mongosh --eval "db.runCommand({ping:1})"` |
| Redis | 7 or newer | `redis-cli ping` |
| RabbitMQ | 3.12 or newer | `rabbitmqctl status` |
| An SMTP account | Gmail with an app password works | needed for verification and reset emails |
| Cloudinary account | free tier is enough | profile pictures |

Social sign in providers (Google, Facebook, GitHub) are optional. Leave their variables empty to switch a provider off. Start the three data services with Docker if you do not have them:

```bash
docker run -d --name garbigo-mongo  -p 27017:27017 mongo:8
docker run -d --name garbigo-redis  -p 6379:6379 redis:7
docker run -d --name garbigo-rabbit -p 5672:5672 -p 15672:15672 rabbitmq:3-management
```

### Run it

```bash
git clone https://github.com/peacemakerbill/garbigo_auth-service.git
cd garbigo_auth-service
cp .env.example .env     # then edit .env, see below
./mvnw spring-boot:run
```

The service starts on <http://localhost:8080>. Check it:

```bash
curl http://localhost:8080/health
```

Open <http://localhost:8080/console/> for the built in console.

### The values you must set first

| `.env` variable | What to put |
|---|---|
| `JWT_SECRET` | A fresh random value: `openssl rand -base64 32`. **Every other Garbigo service must use the same one** |
| `INTERNAL_API_KEY` | A fresh random value. Collection, wallet and messenger send it as `X-Internal-Api-Key`, so they need the same one |
| `MONGODB_URI` | `mongodb://localhost:27017/garbigo_auth` |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | Your SMTP login. For Gmail create an app password and paste it in any shape (spaces and quotes are fine) |
| `CLOUDINARY_*` | The three values from your Cloudinary dashboard |
| `APP_URL` | Where the app lives. Email buttons link back to it |
| `STORAGE_ROOT` | A private folder for collector application documents, outside any web root |
| `INITIAL_ADMIN_EMAILS` | The address of the first administrator. See [Account security](#account-security) |

Write `.env` values without quotes and without trailing spaces. The file is read as a properties file, so quotes become part of the value.

### Make the whole platform sign in with it

| Service | Set these to the same values as here |
|---|---|
| Collection (`8081`) | `JWT_SECRET`, `INTERNAL_API_KEY`, `REDIS_*`, `RABBITMQ_*`, `AUTH_SERVICE_URL` |
| Messenger (`8082`) | `JWT_SECRET`, `INTERNAL_API_KEY`, `AUTH_SERVICE_URL` |
| Wallet (`8084`) | `JWT_SECRET`, `INTERNAL_API_KEY`, `AUTH_SERVICE_URL` |

### First account

```bash
curl -X POST http://localhost:8080/auth/signup -H "Content-Type: application/json" \
  -d '{"firstName":"Amina","lastName":"Otieno","username":"amina","email":"amina@example.com","password":"Str0ng-pass!","phoneNumber":"+254712345678"}'
```

Open the verification link from the email (or from the log if you have not set up SMTP), then sign in with `POST /auth/signin` to receive the token.

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="features"></a>

## <img src="docs/assets/icons/bolt.svg" width="30" height="30" align="top" alt=""/> Features

**Authentication**
- Email + password sign up and sign in, with account-status-aware error messages (unverified / inactive / archived all get a distinct, actionable response)
- Social sign-in via Google, Facebook, and GitHub  -  sign up and sign in are the same request; an unrecognized email creates the account
- Stateless JWT access tokens (`sub`, `userId`, `jti`, `iat`, `exp`) with a Redis-backed revocation denylist, so logout actually invalidates the token instead of just discarding it client-side
- Email verification with resend, and forgot-password / reset-password flows, both backed by short-lived, single-use tokens
- Change password for authenticated users

**Users & Profiles**
- Full profile CRUD: name, username, phone, home address, waste preferences, collection schedule
- Profile picture upload via Cloudinary
- Live location tracking (Redis-backed, low-latency reads/writes)
- Username, email and phone number uniqueness enforced at both the application and database level

**Collector Applications**
- Customers apply to become collectors with a guided form: personal details, service area, vehicle, availability, payout details, emergency contact, references, and consents
- Worldwide ready: any country, ID type (national ID, passport, residence permit), tax ID, payout method (mobile money, bank or wallet), time zone, and international phone numbers
- Document uploads (ID card or passport, passport-style photo, police clearance, driving licence, vehicle registration, insurance, waste transport permit and more) stored privately on the server disk, with the required list adapting to the vehicle and services chosen
- Staff review queue with search and filters, per-document verify or reject, statuses (submitted, in review, more information needed, verified, accepted, rejected, withdrawn), internal notes, and a status timeline
- One-click promotion: an admin presses a single button and the applicant's role changes from `CLIENT` to `COLLECTOR`
- A progress percentage, plain-language checklist, and next steps for the applicant, plus an email at every change

**Social Layer**
- Follow / unfollow, like / unlike, star ratings with written reviews
- Profile view tracking  -  "who viewed me" and "who I viewed"
- Aggregated per-user social stats (followers, following, likes, average rating)

**Platform Concerns**
- Role-based access control (`CLIENT`, `COLLECTOR`, `ADMIN`, `OPERATIONS`, `FINANCE`, `SUPPORT`)
- Admin user management: create, update, archive, activate, verify  -  with safeguards against locking out the last admin
- Redis + Redisson-backed rate limiting
- Consistent JSON error responses everywhere, with request validation (`@NotBlank`, `@Email`) surfaced as plain-language messages
- Asynchronous email delivery and a `user-created` RabbitMQ event for downstream services to consume

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="tech-stack"></a>

## <img src="docs/assets/icons/package.svg" width="30" height="30" align="top" alt=""/> Tech Stack

| Layer | Technology |
|---|---|
| Language / Runtime | Java 21 |
| Framework | Spring Boot 4.1.1 (Spring Security 7.1.1, Spring Data MongoDB, Spring Data Redis) |
| Primary Database | MongoDB |
| Cache / Ephemeral Store | Redis (Lettuce driver) + Redisson (distributed rate limiting) |
| Messaging | RabbitMQ (Spring AMQP) |
| Authentication | JSON Web Tokens (`jjwt` 0.12.x) |
| Social Sign-In | Google Identity Services, Facebook Graph API, GitHub OAuth |
| Media Storage | Cloudinary (profile pictures) |
| Document Storage | Local or mounted disk folder (collector application documents) |
| Phone Numbers | libphonenumber (international validation, saved in E.164 format) |
| Email | Spring Mail (SMTP) + Thymeleaf templates |
| Object Mapping | ModelMapper |
| Build Tool | Maven |
| Validation | Jakarta Bean Validation |

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="architecture"></a>

## <img src="docs/assets/icons/layers.svg" width="30" height="30" align="top" alt=""/> Architecture

```mermaid
flowchart TD
    Client["Client Apps (Web / Mobile)"] -->|"REST + Bearer JWT"| Auth[Garbigo Auth Service]

    Auth --> Mongo[("MongoDB  -  Users, Tokens, Social Graph")]
    Auth --> Redis[("Redis  -  JWT Denylist, Live Location, Rate Limits")]
    Auth --> Rabbit[["RabbitMQ  -  user-created events"]]
    Auth --> SMTP[/"SMTP  -  Verification & Reset Emails"/]
    Auth --> Cloudinary[("Cloudinary  -  Profile Pictures")]

    Auth -.OAuth.-> Google["Google Sign-In"]
    Auth -.OAuth.-> Facebook["Facebook Login"]
    Auth -.OAuth.-> GitHub["GitHub OAuth"]

    Rabbit -.consumed by.-> Downstream["Other Garbigo Microservices"]
```

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="sequence-diagrams"></a>

## <img src="docs/assets/icons/route.svg" width="30" height="30" align="top" alt=""/> Sequence Diagrams

### Sign Up and Email Verification

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant C as Client App
    participant A as Auth Service
    participant M as MongoDB
    participant Q as RabbitMQ
    participant E as Email (SMTP)

    U->>C: Fill signup form
    C->>A: POST /auth/signup
    A->>M: Check email / username / phone uniqueness
    alt Already registered
        A-->>C: 400 "This email is already registered..."
    else Available
        A->>M: Save new User (verified = false)
        A->>M: Save VERIFICATION token
        A->>Q: Publish user-created event
        A-->>E: Send verification email (async)
        A-->>C: 200 "Check your email to verify your account"
    end
    E-->>U: Verification email delivered
    U->>C: Click verification link
    C->>A: GET /auth/verify?token=...
    A->>M: Validate token & expiry
    alt Expired
        A-->>C: 400 "This verification link has expired..."
    else Valid
        A->>M: Set user.verified = true
        A-->>C: 200 "Account verified successfully"
    end
```

### Sign In

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant C as Client App
    participant A as Auth Service
    participant S as Spring Security
    participant M as MongoDB

    U->>C: Enter email + password
    C->>A: POST /auth/signin
    A->>S: authenticate(email, password)
    S->>M: loadUserByUsername(email)
    alt Account disabled (unverified / inactive / archived)
        S-->>A: DisabledException
        A->>M: Inspect verified / active / archived flags
        A-->>C: 400 status-specific friendly message
    else Wrong email or password
        S-->>A: BadCredentialsException
        A-->>C: 400 "Invalid email or password"
    else Success
        S-->>A: Authenticated principal
        A->>A: Generate JWT (sub, userId, jti, iat, exp)
        A-->>C: 200 { token, role, expiresAt }
    end
```

### Social Login Google and Facebook

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant C as Client App
    participant P as Google / Facebook SDK
    participant A as Auth Service
    participant M as MongoDB

    U->>C: Tap "Continue with Google / Facebook"
    C->>P: Native sign-in
    P-->>C: ID token (Google) / access token (Facebook)
    C->>A: POST /auth/social/google or /auth/social/facebook
    A->>P: Verify token
    P-->>A: Token valid + profile (email, name)
    A->>M: findByEmail(email)
    alt New user
        A->>M: Create pre-verified account
    else Existing user
        A->>M: Load existing account
    end
    A-->>C: 200 { token, role, expiresAt }
```

### Social Login GitHub

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant C as Client App
    participant G as GitHub
    participant A as Auth Service
    participant M as MongoDB

    U->>C: Tap "Continue with GitHub"
    C->>G: Redirect to /login/oauth/authorize
    U->>G: Approve access
    G-->>C: Redirect back with ?code=...
    C->>A: POST /auth/social/github { token: code }
    A->>G: Exchange code for access token
    G-->>A: access_token
    A->>G: GET /user (falls back to /user/emails if private)
    G-->>A: Profile + verified email
    A->>M: findOrCreate user by email
    A-->>C: 200 { token, role, expiresAt }
```

> GitHub is the odd one out: it never hands the client a ready-made token the way Google/Facebook do. The client only ever sees a short-lived, single-use `code`  -  exchanging it for a real access token has to happen server-side, since that step requires the client secret.

### Logout and Token Revocation

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant C as Client App
    participant A as Auth Service (JwtFilter)
    participant R as Redis

    U->>C: Tap "Logout"
    C->>A: POST /auth/logout (Bearer token)
    A->>A: Extract jti + remaining validity from token
    A->>R: SET revoked:jti:{jti} = true (TTL = remaining validity)
    A-->>C: 200 "Logged out successfully"

    Note over C,A: Later, same token reused
    C->>A: GET /users/profile (Bearer old token)
    A->>R: isRevoked(jti)?
    R-->>A: true
    A-->>C: 401 "You have been signed out. Please sign in again."
```

### Forgot Password

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant C as Client App
    participant A as Auth Service
    participant M as MongoDB
    participant E as Email (SMTP)

    U->>C: Request password reset
    C->>A: POST /auth/reset-password/request
    A->>M: findByEmail(email)
    A->>M: Save RESET token (1 hour expiry)
    A-->>E: Send reset email (async)
    A-->>C: 200 "Password reset link sent to email"
    U->>C: Click link, enter new password
    C->>A: POST /auth/reset-password/confirm?token=...
    A->>M: Validate token & expiry
    alt Expired
        A-->>C: 400 "This password reset link has expired..."
    else Valid
        A->>M: Update password (BCrypt)
        A-->>C: 200 "Password reset successfully"
    end
```

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="api-reference"></a>

## <img src="docs/assets/icons/code.svg" width="30" height="30" align="top" alt=""/> API Reference

All endpoints are prefixed with the service's base URL.

![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) no token needed &nbsp;&nbsp;
![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) valid Bearer token required &nbsp;&nbsp;
![Admin](https://img.shields.io/badge/-Admin-9C27B0?style=flat-square) ADMIN role required &nbsp;&nbsp;
![Internal](https://img.shields.io/badge/-Internal-2196F3?style=flat-square) X-Internal-Api-Key header required, no user token

**Auth**  -  `/auth`

| Method | Endpoint | Access | Description |
|---|---|---|---|
| POST | `/auth/signup` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Create an account |
| POST | `/auth/signin` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Email + password sign in |
| POST | `/auth/logout` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Revoke the current token |
| GET | `/auth/verify?token=` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Verify an account via emailed link |
| POST | `/auth/resend-verification` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Request a new verification email |
| POST | `/auth/reset-password/request` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Start a password reset |
| POST | `/auth/reset-password/confirm?token=` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Complete a password reset |
| POST | `/auth/change-password` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Change password (authenticated) |
| POST | `/auth/social/google` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Sign up / sign in with Google |
| POST | `/auth/social/facebook` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Sign up / sign in with Facebook |
| POST | `/auth/social/github` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Sign up / sign in with GitHub |

**Users**  -  `/users`

| Method | Endpoint | Access | Description |
|---|---|---|---|
| GET | `/users/profile` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Get the current user's profile |
| PUT | `/users/profile` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Update profile fields |
| PUT | `/users/profile/picture` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Upload a profile picture |
| POST | `/users/live-location` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Push a live location update |
| GET | `/users/live-location/{userId}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Read a user's current location |
| GET | `/users/collectors` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Search collectors |
| GET / POST | `/users` | ![Admin](https://img.shields.io/badge/-Admin-9C27B0?style=flat-square) | List / create users |
| PUT / DELETE | `/users/{id}` | ![Admin](https://img.shields.io/badge/-Admin-9C27B0?style=flat-square) | Update / delete a user |
| PUT | `/users/{id}/archive`, `/unarchive`, `/activate`, `/deactivate`, `/verify`, `/unverify` | ![Admin](https://img.shields.io/badge/-Admin-9C27B0?style=flat-square) | Account status controls |
| GET | `/users/admin/overview` | ![Admin](https://img.shields.io/badge/-Admin-9C27B0?style=flat-square) | Counts for the admin command centre: accounts by role and state, joins per day, collector applications by status |
| GET | `/security/admin/summary` | ![Admin](https://img.shields.io/badge/-Admin-9C27B0?style=flat-square) | Sign-ins and failures, risk levels, active sessions, trusted devices, events by kind and the latest security events |

**Social**  -  `/social`

| Method | Endpoint | Access | Description |
|---|---|---|---|
| GET | `/social/profile/{userId}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Rich profile summary + live location |
| POST / DELETE | `/social/follow/{userId}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Follow / unfollow |
| GET | `/social/followers/{userId}`, `/following/{userId}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Follower / following lists |
| POST / DELETE | `/social/like` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Like / unlike |
| POST / PUT / DELETE | `/social/review`, `/review/{id}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Submit, edit, or delete a review |
| GET | `/social/reviews/{targetId}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Reviews for a target |
| GET | `/social/stats/{userId}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Followers, following, likes, average rating |

**Profile Views**  -  `/profile-views`

| Method | Endpoint | Access | Description |
|---|---|---|---|
| POST | `/profile-views/{viewedUserId}` | ![Public](https://img.shields.io/badge/-Public-4CAF50?style=flat-square) | Record a view (anonymous if unauthenticated) |
| GET | `/profile-views/my-stats` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | View statistics for the current user |
| GET | `/profile-views/who-viewed-me`, `/who-i-viewed` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | View history |

**Collector Applications**  -  `/collector-applications`

Applicant endpoints, for signed-in `CLIENT` users:

| Method | Endpoint | Access | Description |
|---|---|---|---|
| GET | `/collector-applications/options` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Counties, vehicle types, service types, days, statuses, upload limits |
| GET | `/collector-applications/requirements` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Documents needed for a vehicle type and services (`?vehicleType=&serviceTypes=`) |
| GET | `/collector-applications/me` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | My application, progress, checklist, and timeline |
| GET | `/collector-applications/me/history` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | My past applications |
| PUT | `/collector-applications/me` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Save details (partial updates, creates the draft) |
| POST | `/collector-applications/me/documents` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Upload one document (`multipart/form-data`: `type`, `file`) |
| DELETE | `/collector-applications/me/documents/{documentId}` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Remove a document |
| GET | `/collector-applications/me/documents/{documentId}/file` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Open my uploaded file |
| POST | `/collector-applications/me/submit` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Submit or resubmit |
| POST | `/collector-applications/me/withdraw` | ![Auth](https://img.shields.io/badge/-Auth-EF5350?style=flat-square) | Withdraw the application |

Staff endpoints, for `ADMIN`, `OPERATIONS`, `FINANCE`, and `SUPPORT`:

| Method | Endpoint | Access | Description |
|---|---|---|---|
| GET | `/collector-applications` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Search and filter (`q`, `status`, `vehicleType`, `country`, `region`, `serviceType`, `unassigned`, `assignedTo`, dates, sorting, paging) |
| GET | `/collector-applications/stats` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Counts by status, unassigned, oldest waiting |
| GET | `/collector-applications/{id}` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Full application with documents, blockers, timeline, internal notes |
| POST | `/collector-applications/{id}/claim` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Assign to me and start the review |
| PATCH | `/collector-applications/{id}/status` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Change status, with a note for the applicant |
| PATCH | `/collector-applications/{id}/documents/{documentId}/review` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Verify or reject a document |
| GET | `/collector-applications/{id}/documents/{documentId}/file` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Open an uploaded document |
| POST | `/collector-applications/{id}/notes` | ![Staff](https://img.shields.io/badge/-Staff-FB8C00?style=flat-square) | Add an internal note |
| POST | `/collector-applications/{id}/promote` | ![Admin](https://img.shields.io/badge/-Admin-9C27B0?style=flat-square) | Make the applicant a collector |

Request and response examples for every endpoint are in [docs/COLLECTOR_APPLICATIONS.md](docs/COLLECTOR_APPLICATIONS.md).

**Internal**  -  `/internal` (service-to-service only)

| Method | Endpoint | Access | Description |
|---|---|---|---|
| GET | `/internal/users` | ![Internal](https://img.shields.io/badge/-Internal-2196F3?style=flat-square) | Full user data (everything except the password hash) for other microservices building a local read model |
| GET | `/internal/live-locations` | ![Internal](https://img.shields.io/badge/-Internal-2196F3?style=flat-square) | Every live position shared in the last two hours, with its age in seconds, for the admin live map |

`Internal` endpoints authenticate exclusively via an `X-Internal-Api-Key` header matching the shared `INTERNAL_API_KEY` secret  -  not a user's JWT, and not gated by any business role, even `ADMIN`. See [Security Highlights](#security-highlights).

A ready-to-import Postman collection is included in the repository for quick exploration of every endpoint above.

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="directory-and-internal-endpoints"></a>

## <img src="docs/assets/icons/plug.svg" width="30" height="30" align="top" alt=""/> Directory and internal endpoints

Other Garbigo services read profiles and send email through the auth service, so they never hold user data of their own.

| Method | Path | Auth | Used by | Description |
|---|---|---|---|---|
| GET | `/directory/me` | JWT | Messenger, apps | The caller's own profile summary |
| GET | `/directory/users/{id}` | JWT | Messenger | One user's summary |
| GET | `/directory/users` | JWT | Messenger | Several users by id (`ids=a,b,c`) |
| GET | `/directory/search` | JWT | Messenger | Find people by name, username or email |
| GET | `/directory/me/following`, `/directory/me/followers` | JWT | Messenger | The caller's follow lists |
| GET | `/directory/follows/{targetId}` | JWT | Messenger | Whether the caller follows a user |
| GET | `/internal/users` | `X-Internal-Api-Key` | Collection | Page through every user for the local mirror |
| GET | `/internal/users/{email}/details` | `X-Internal-Api-Key` | Wallet, C2B | One user's details by email |
| GET | `/internal/users/validate-email/{email}` | `X-Internal-Api-Key` | Wallet | Whether an email belongs to an account |
| POST | `/internal/notifications/email` | `X-Internal-Api-Key` | Messenger, Collection | Send a templated Garbigo email |

A new account also publishes a `user-created` event to RabbitMQ (`RABBITMQ_QUEUE_USER_CREATED`). The collection service consumes it to fill its user mirror.

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="account-security"></a>

## <img src="docs/assets/icons/shield.svg" width="30" height="30" align="top" alt=""/> Account security

Beyond the sign in itself, the service watches how an account is used. The details, settings and limits are in [`docs/ACCOUNT_SECURITY.md`](docs/ACCOUNT_SECURITY.md) and the endpoints are in [`docs/AUTH_SERVICE_API.md`](docs/AUTH_SERVICE_API.md).

| Feature | What it does |
|---|---|
| Administrator provisioning | No admin password lives in code. `INITIAL_ADMIN_EMAILS` and `AUTO_ADMIN_EMAILS` decide who may become `ADMIN`, and up to three accounts can be created from `ADMIN_n_*` values in `.env` |
| Sign in alerts | An email when a new device or place signs in, with a one click "this was not me" link |
| Devices and sessions | `GET /security/devices` and `/security/sessions` list where the account is signed in. A device can be trusted, removed, or all other sessions revoked |
| Suspicious sign in detection | Unusual places, repeated failures and rapid retries raise a security event and slow the account down |
| Staff view | `GET /security/admin/events` and `POST /security/admin/users/{userId}/revoke-sessions` for administrators |

| Endpoint | Description |
|---|---|
| `GET /security/devices`, `/security/devices/{id}` | Known devices |
| `POST`, `DELETE /security/devices/{id}/trust` | Trust or untrust a device |
| `DELETE /security/devices/{id}` | Forget a device |
| `POST /security/devices/revoke-remembered` | Forget every remembered device |
| `GET /security/sessions`, `DELETE /security/sessions/{id}` | List and end sessions |
| `POST /security/sessions/revoke-others` | Sign out everywhere else |
| `GET /security/activity` | Recent sign in activity |
| `POST /security/actions/inspect`, `/report-unauthorized` | The "this was not me" flow from an email link |

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="email-templates"></a>

## <img src="docs/assets/icons/mail.svg" width="30" height="30" align="top" alt=""/> Email templates

Every email uses one Garbigo layout in `src/main/resources/templates/emails/`: the logo header, a tone strip (welcome, security, notice), a call to action button and a footer with the support address. Logos are attached as inline images, so they show in Gmail and Outlook without the reader loading remote pictures.

| Template | Sent when |
|---|---|
| `verify-account.html` | After sign up, and on resend |
| `reset-password.html` | After a forgot password request |
| `security-notice.html` | New device or place, password change, revoked sessions |
| `application-update.html` | Each change to a collector application |
| `notice.html` | General notices, including the ones other services ask for through `/internal/notifications/email` |
| `layout.html` | The shared frame all of the above use |

Branding comes from `APP_NAME`, `APP_URL`, `SUPPORT_EMAIL`, `COMPANY_NAME` and `COMPANY_ADDRESS`.

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="environment-variables"></a>

## <img src="docs/assets/icons/sliders.svg" width="30" height="30" align="top" alt=""/> Environment Variables

Configuration is loaded from `.env` at startup (via `spring.config.import`), falling back to sane local defaults where one exists. Copy `.env.example` to `.env` and fill in real values  -  `.env` itself is git-ignored.

| Variable | Purpose |
|---|---|
| `MONGODB_URI` | MongoDB connection string |
| `REDIS_HOST`, `REDIS_PORT` | Redis connection |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | RabbitMQ connection |
| `RABBITMQ_QUEUE_USER_CREATED` | Queue name for the user-created event |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | Outbound SMTP for verification/reset emails |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Profile picture storage |
| `JWT_SECRET`, `JWT_EXPIRATION` | Token signing key and lifetime (seconds) |
| `RATE_LIMIT_REQUESTS_PER_MINUTE` | Per-client request cap |
| `SERVER_PORT` | HTTP port |
| `APP_URL` | Base URL used to build links in emails |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google Sign-In. The client id verifies ID tokens from a phone app. The secret is only needed for the browser flow on web and desktop |
| `FACEBOOK_APP_ID`, `FACEBOOK_APP_SECRET` | Facebook Login |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | GitHub OAuth |
| `INTERNAL_API_KEY` | Shared secret other microservices send in the `X-Internal-Api-Key` header |
| `STORAGE_MODE` | `LOCAL` (default) saves documents in `STORAGE_ROOT`. `NETWORK` saves them on a NAS share mounted on the server |
| `STORAGE_ROOT` | LOCAL mode. Folder where collector application documents are saved. Required in LOCAL mode, no default |
| `STORAGE_NETWORK_PROTOCOL`, `STORAGE_NETWORK_HOST`, `STORAGE_NETWORK_SHARE` | NETWORK mode. SMB or NFS, the NAS address, and the share name (SMB) or exported path (NFS). Used to check the right share is mounted |
| `STORAGE_NETWORK_MOUNT_PATH`, `STORAGE_NETWORK_DIRECTORY`, `STORAGE_NETWORK_REQUIRE_MOUNT` | NETWORK mode. Where the share is mounted (required, no default), the folder inside it, and whether to refuse writes when it is not mounted |
| `STORAGE_APPLICATIONS_FOLDER`, `STORAGE_RESTRICT_PERMISSIONS` | Optional. Sub folder for applications, and owner-only permissions on new files |
| `COLLECTOR_APPLICATION_MAX_FILE_MB` | Optional. Upload limit per document, default 5 |
| `COLLECTOR_APPLICATION_REVIEW_DAYS` | Optional. The "we usually reply within N working days" text, default 3 |
| `COLLECTOR_APPLICATION_PAGE_PATH` | Optional. Front-end route the email button opens, default `/collector/application` |

<br/>

### Account security and administrators

| Variable | Purpose |
|---|---|
| `INITIAL_ADMIN_EMAILS` | Comma separated. On every start a verified account with one of these addresses becomes `ADMIN`. If none exists an invitation email is sent |
| `AUTO_ADMIN_EMAILS` | Comma separated. An account that proves it owns one of these addresses becomes `ADMIN` at that moment |
| `SECURITY_ADMIN_INVITATION_RESEND_DAYS` | Days between invitation emails to the same address, default 7 |
| `SECURITY_ADMIN_REGISTER_PATH` | App route the invitation email opens |
| `SECURITY_ADMIN_VERIFICATION_REQUIRES_NEW_PASSWORD` | When `true`, a password set before the address was verified is discarded and the owner chooses a new one |
| `ADMIN_SEED_ENABLED`, `ADMIN_SEED_MIN_PASSWORD_LENGTH` | Create admin accounts from `.env` on start, and the minimum length of their one time password |
| `ADMIN_1_*`, `ADMIN_2_*`, `ADMIN_3_*` | Email, username, names, phone and one time password of up to three seeded admins. Sign in, change the password, then remove it from the file |
| `COLLECTOR_APPLICATION_STAFF_PAGE_PATH` | App route staff open from the "application resubmitted" email |
| `COLLECTOR_APPLICATION_REAPPLY_COOLDOWN_DAYS` | Days a rejected applicant must wait. `0` means no wait |
| `COLLECTOR_APPLICATION_MAX_ATTEMPTS` | Most applications one person may make. `0` means no limit |
| `PROFILE_PICTURE_FOLDER`, `PROFILE_PICTURE_MAX_MB`, `PROFILE_PICTURE_MAX_EDGE_PX` | Where profile pictures live inside the configured storage, the upload limit, and the longest side they are shrunk to |
| `PUBLIC_BASE_URL` | Public address of this service, used to build profile picture links. Empty uses the address of the request |
| `ID_VERIFICATION_ENABLED`, `ID_VERIFICATION_OCR_COMMAND`, `ID_VERIFICATION_OCR_LANGUAGES` | Switch the automatic identity document check on or off, the Tesseract command, and the language packs it reads with (joined by `+`) |
| `ID_VERIFICATION_MAX_ATTEMPTS_PER_DAY`, `ID_VERIFICATION_MAX_ACCOUNTS_PER_DOCUMENT` | Tries one account may make in 24 hours, and how many accounts may share one document number (default 1) |

`.env.example` lists every variable with comments, including the sign in alert and device settings described in [`docs/ACCOUNT_SECURITY.md`](docs/ACCOUNT_SECURITY.md).

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="social-login-setup"></a>

## <img src="docs/assets/icons/sliders.svg" width="30" height="30" align="top" alt=""/> Admin settings for every service

Administrators open **Services and settings** (System menu) to see and change every environment variable of the auth,
collection, messenger, wallet and C2B services, without editing a `.env` file and without a restart.

- **Where the list comes from.** Each service reads its `application.yml` when it starts and lists every property that
  takes its value from an environment variable, such as `${MAIL_PASSWORD:}`. A variable added later shows up by itself.
- **Instant.** A saved value replaces the `.env` value. The service hands it to every bean that reads it with `@Value`,
  binds the configuration classes again, and rebuilds what it made from the old value (the mail sender, for example).
  Settings that a bean builds once when the service starts (a Redis connection, a scheduler time) are marked
  *Needs a restart*, and the page says so after a change.
- **Secrets.** Passwords, keys and tokens are encrypted with AES-256-GCM before they are saved
  (`SETTINGS_ENCRYPTION_KEY`, or `INTERNAL_API_KEY` when that is not set) and are never sent back to the app.
- **Kept in `.env`.** The database address, `INTERNAL_API_KEY`, the token secret and the server port are shown but locked:
  the service needs them before it can reach the database, or every service has to share the same value.
- **Use .env.** Resets one setting to the `.env` value.
- **How it is wired.** The app only talks to this service. `GET/PUT/DELETE /admin/services/{id}/settings` (ADMIN only)
  handles the auth service itself and forwards the others to their `/internal/settings` with `X-Internal-Api-Key`.
  Set `COLLECTION_SERVICE_URL`, `MESSENGER_SERVICE_URL`, `WALLET_SERVICE_URL` and `C2B_SERVICE_URL` when a service is not on
  its usual port.
- **Email.** `POST /admin/mail/test` signs in to the mail server and sends a test message, and says in plain words what
  failed. `GET /admin/mail/status` shows the account in use and how long the password is.

## <img src="docs/assets/icons/users.svg" width="30" height="30" align="top" alt=""/> Social Login Setup

Google, Facebook, and GitHub all follow the same pattern. Sign up and sign in are a single request: the client obtains a credential from the provider and posts it to this service, which verifies it with the provider and returns its own JWT. There is no separate registration step and no password involved.

| Provider | Endpoint | What the client sends as `token` | Backend `.env` values |
|---|---|---|---|
| Google | `POST /auth/social/google` | Google ID token from a phone app, or, with `redirectUri`, the one-time `code` from the browser flow | `GOOGLE_CLIENT_ID`. Add `GOOGLE_CLIENT_SECRET` for the browser flow, where this service trades the code for the ID token. |
| Facebook | `POST /auth/social/facebook` | Facebook user access token with the `email` permission, or, with `redirectUri`, the one-time `code` from the browser flow | `FACEBOOK_APP_ID`, `FACEBOOK_APP_SECRET` |
| GitHub | `POST /auth/social/github` | One-time OAuth `code` | `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` |

**Browser flow for web and desktop.** The Google and Facebook phone SDKs do not run in a browser tab or on Linux, Windows or macOS desktop. For those, the app opens the provider's page, the person approves, and the app sends the one-time `code` together with the exact `redirectUri` it used:

```json
{ "token": "<code from the address bar>", "redirectUri": "http://localhost:3000" }
```

The redirect address must be listed in the provider's console (Google: Authorized redirect URIs of the Web application client. Facebook: Valid OAuth Redirect URIs). When a provider's values are empty in `.env`, the endpoint answers "<Provider> sign-in is not set up on this server yet." and the log says which variable is empty.

**Email.** On start the service opens one connection to the mail server and logs a line beginning with `MAIL:` saying whether it could sign in. Gmail needs an App Password (2-Step Verification on) in `MAIL_PASSWORD`, with the full address in `MAIL_USERNAME`. Paste the password any way you like: one plain string, in groups of four with spaces, or wrapped in single or double quotes. The service tries it with and without the spaces. Failed emails log the reason, never the address or password.

All three endpoints are public (no `Authorization` header needed). Request body, the same for all three:

```json
{ "token": "<credential from the provider>" }
```

Successful response:

```json
{
    "token": "<this service's JWT>",
    "role": "CLIENT",
    "expiresAt": "2026-11-04T22:27:38.539070694Z"
}
```

The returned JWT is the same kind of token that `POST /auth/login` returns, so it works with every protected endpoint and with `POST /auth/logout`.

How accounts are matched:

- An email with no account yet creates a new `CLIENT` account, marked verified, with no password. The provider's display name is split so the first word becomes `firstName` and the last word becomes `lastName`. A single-word name fills `firstName` only.
- An email that already has an account signs in to that account, whether it was created by password or by another provider. If that account was unverified, it becomes verified.
- Facebook and GitHub accounts must expose an email address. Without one, the request fails with a message asking the person to add one, and no account is created.
- The email is the identity. Signing in with Google and later with GitHub using the same email reaches the same account.

Common error responses, the same shape as the rest of the API:

```json
{ "message": "We couldn't sign you in with GitHub. Please try again." }
```

When a login fails, the real reason is printed in the service console under a tag such as `GOOGLE LOGIN`, `FACEBOOK LOGIN`, or `GITHUB LOGIN`. Clients only ever see the friendly message.

### The Test Console

`oauth-test/social-login-test.html` is a single page that exercises all three providers. It needs no build step and no dependencies, and it never sees a client secret.

What it does:

- Runs the Google, Facebook, or GitHub login and shows each step as it happens: approve, provider token, Garbigo checks it, Garbigo JWT.
- **Sign in with Garbigo** mode posts the provider token to the matching `/auth/social/...` endpoint and shows the JWT, its role and expiry, and a button for `GET /users/profile` and `POST /auth/logout`.
- **Get the token only** mode keeps the provider token on the page, with a copy button for the token, the request body, and the URL, so it can be sent from Postman.
- Logs every request and response, with errors shown exactly as the service returns them.

Run it:

1. Start the auth service.
2. Serve only the test folder:
   ```bash
   cd oauth-test
   python3 -m http.server 3000 --bind 127.0.0.1
   ```
   Never start this server from the project root, because a static file server would expose `.env`.
3. Open `http://localhost:3000/social-login-test.html`. Do not open the file directly, because every provider rejects `file://` origins.
4. Open **Configuration** in the sidebar and enter the backend URL (`http://localhost:8080`), the Google client ID, the Facebook app ID, and the GitHub client ID. These are public identifiers. Never enter a client secret or app secret. Click **Save and reload**.
5. For GitHub, copy the callback URL shown in Configuration into your GitHub OAuth App as the **Authorization callback URL**. It is `http://localhost:3000/social-login-test.html`.

Provider notes:

- **Google** works as soon as the client ID and authorized origins are set up (see the Google section below).
- **GitHub** redirects to GitHub and returns to the same page, which reads the code itself. There is nothing to copy by hand.
- **Facebook** only allows its login popup from https pages. Over `http://localhost`, create a token in the Graph API Explorer and paste it into the Facebook card on the page.

### Google Setup and Testing

**Google Cloud Console**

1. Open APIs and Services, then Credentials, and create an OAuth client with application type **Web application**. Other types (Android, iOS, Desktop) have no JavaScript origins and fail with `invalid_client`.
2. Under **Authorized JavaScript origins**, add `http://localhost:3000` and `http://localhost`. Enter them exactly, with no trailing slash and no path. Leave **Authorized redirect URIs** empty. Changes can take a few minutes to apply.
3. On the OAuth consent screen, fill in the app name, support email, and developer contact email. While the publishing status is **Testing**, add each Google account you will sign in with under **Test users**.
4. Copy the **Client ID** (it ends in `.apps.googleusercontent.com`) into `GOOGLE_CLIENT_ID` in `.env`, then restart the service.

**Testing with the test console**

The Test Console gets a real Google ID token, decodes its claims, and posts it to this service.

1. Set up the Test Console as described above, with your Google client ID saved in Configuration.
2. Click **Continue with Google** and sign in. In token only mode the ID token is shown on the page.
3. In sign in mode the page posts it to `/auth/social/google` and shows the JWT.
4. The first call creates the account. Calling again, with the same token (valid for about an hour) or a fresh one, signs in to the same account without creating a duplicate.

To test from Postman instead, switch the console to **Get the token only**, click the Google button, and copy the request body it shows.

**Troubleshooting**

| What you see | Cause |
|---|---|
| Popup shows `invalid_request` with `origin=file://` | The page was opened as a local file. Serve it over `http://localhost:3000` as above. |
| Popup shows `invalid_client` with "no registered origin" | The OAuth client has no Authorized JavaScript origins, or it is not a Web application client. |
| Popup shows a plain `400` saying the request is malformed | The value entered is not a Google client ID. It should end in `.apps.googleusercontent.com`. |
| Popup shows `access_denied` | The consent screen is in Testing and your account is not listed under Test users. |
| `400` "We couldn't verify your Google account" | The ID token failed verification: it expired, was issued for a different client ID than `GOOGLE_CLIENT_ID`, or is an access token instead of an ID token. The service console prints the reason. |

### Facebook Setup and Testing

**Meta for Developers**

1. Create an app, or use your existing one. When asked for a use case, choose **Authenticate and request data from users with Facebook Login**.
2. From App settings, then Basic, copy the **App ID** and **App Secret** into `FACEBOOK_APP_ID` and `FACEBOOK_APP_SECRET` in `.env`, then restart the service.
3. Add the email permission. Open Use cases, click **Customize** on the Facebook Login use case, then under **Permissions and features** add `email`. Meta does not add it for you, and without it every token carries only `public_profile`, which contains no email address.
4. While the app is in **Development** mode, only accounts with a role on the app (administrator, developer, or tester) can log in. Add your test account under App roles. Going live for the public requires Meta app review for the `email` permission.

**Testing with the Graph API Explorer**

The Facebook JavaScript SDK only allows its login popup from `https` pages, so the Test Console's Facebook button does not work over `http://localhost`. The Graph API Explorer is the quickest way to get a real token. You can paste that token into the Facebook card on the Test Console, or send it from Postman.

1. Open the Graph API Explorer at `developers.facebook.com/tools/explorer` and pick your app under **Meta App**. It must be the same app as `FACEBOOK_APP_ID`: the service checks the `app_id` Facebook reports for the token and rejects tokens issued to any other app.
2. Under **Permissions**, add `email` and `public_profile`, then click **Generate Access Token** and approve the dialog.
3. Before using the token, confirm it with the Access Token Debugger at `developers.facebook.com/tools/debug/accesstoken`. Check that:
   - **App ID** equals your `FACEBOOK_APP_ID`.
   - **Scopes** lists `email` as well as `public_profile`.
   - **Expires** is in the future. User tokens last about an hour.
4. Confirm Facebook actually returns an email by running this in the Explorer:
   ```
   me?fields=id,name,email
   ```
   If the response has no `email`, the account has no email on Facebook, or the permission was not granted. Fix that first, because the service will reject the token for the same reason.
5. Send the token:
   ```
   POST {{base_url}}/auth/social/facebook
   { "token": "<user access token>" }
   ```
6. The first call creates the account. Calling again with the same Facebook account signs in to it. After adding a permission, always generate a new token, because old tokens keep the permissions they were issued with.

**Troubleshooting**

| What you see | Cause |
|---|---|
| `400` "We couldn't verify your Facebook account" | The token is invalid or expired, or was issued to a different app than `FACEBOOK_APP_ID`. In the second case the service console prints `FACEBOOK LOGIN: token was issued for a different app`. |
| `400` "Your Facebook account didn't share an email address" | The `email` permission is missing from the app's use case or from the token (Scopes shows only `public_profile`), or the Facebook account has no email. Add the permission, generate a new token, and try again. |
| Facebook blocks the login dialog | The app is in Development mode and the account has no role on it. |
| Explorer shows a different app than expected | The **Meta App** dropdown is set to another app. Switch it and generate a new token. |

### GitHub Setup and Testing

GitHub never hands the client a ready-made token. It gives a short-lived `code`, and exchanging that for an access token requires the client secret, so the exchange happens inside this service. The client secret never leaves the backend.

**GitHub OAuth App**

1. Open Settings, then Developer settings, then OAuth Apps, and create a new OAuth App.
2. Set **Authorization callback URL** to any URL you control. For local testing `http://localhost:3000/callback` or even `http://localhost:8080/login/oauth2/code/github` both work. The page does not need to exist, because all you need from it is the `code` in the address bar. A real client app would use its own callback URL and send the code to this service.
3. Copy the **Client ID** into `GITHUB_CLIENT_ID`, generate a **Client secret** and copy it into `GITHUB_CLIENT_SECRET`, then restart the service.

**Testing in the browser and Postman**

The quickest way is the Test Console: set the GitHub callback URL to `http://localhost:3000/social-login-test.html`, click **Continue with GitHub**, and the page handles the code. The manual steps below work with any callback URL.

1. Open this in a browser, with your own client ID:
   ```
   https://github.com/login/oauth/authorize?client_id=YOUR_GITHUB_CLIENT_ID&scope=user:email
   ```
2. Approve. The browser lands on your callback URL with the code in the address bar, for example:
   ```
   http://localhost:8080/login/oauth2/code/github?code=a1b2c3d4e5f6a7b8c9d0&iss=https%3A%2F%2Fgithub.com%2Flogin%2Foauth
   ```
   The page itself may show a 403 or 404. That is expected and harmless. Copy only the value between `code=` and `&iss=`. If there is no `&iss=`, copy everything after `code=`.
3. Within 10 minutes, send it:
   ```
   POST {{base_url}}/auth/social/github
   { "token": "<the code>" }
   ```

Each code works once. For a second login, repeat these steps to get a fresh code. Keep `scope=user:email` in the URL, which lets accounts with a private email address sign in: the service falls back to GitHub's `/user/emails` list and picks the primary verified address.

**Troubleshooting**

| What you see | Cause |
|---|---|
| `400` "We couldn't sign you in with GitHub" | The code exchange failed. The service console prints `GITHUB LOGIN: code exchange failed:` followed by GitHub's own error, such as `bad_verification_code` (code reused or expired) or `incorrect_client_credentials` (wrong client ID or secret). |
| `400` "Your GitHub account needs a verified email address" | The account has no verified email, or `user:email` was missing from the authorize URL. |
| Callback page shows 403 or 404 | Expected. Nothing handles that path. Copy the code from the address bar. |
| Code copied with extra text such as `&iss=...` | Only the value after `code=` and before the next `&` is the code. |

### Verifying a Social Login

After any successful social login, check the result the same way for all three providers.

1. Call a protected endpoint with the returned token:
   ```
   GET {{base_url}}/users/profile
   Authorization: Bearer <token>
   ```
   The profile should show the provider's name, the email, `verified: true`, and role `CLIENT`.
2. Check the stored document in MongoDB:
   ```js
   db.users.findOne({ email: "you@example.com" }, { password: 1, verified: 1, role: 1, firstName: 1, lastName: 1 })
   ```
   Social-only accounts have no `password` field, `verified` is `true`, and `role` is `CLIENT`.
3. Repeat the login and confirm that no second document appears for the same email:
   ```js
   db.users.countDocuments({ email: "you@example.com" })
   ```
   The count must stay at `1`.

**Test checklist for each provider**

| Case | Expected result |
|---|---|
| First login with a new email | `200`, account created, token returned |
| Second login with the same account | `200`, same account, no duplicate |
| Login with an email that already registered by password | `200`, signs in to the existing account and marks it verified |
| Garbage token such as `abc` | `400` with a friendly "We couldn't verify your account" or "We couldn't sign you in" message, no stack trace in the response |
| Expired or reused credential | `400` with the same friendly message |
| Provider account with no email (Facebook and GitHub) | `400` asking the person to add an email, no account created |
| Returned token on `POST /auth/logout` | Token is revoked and can no longer be used |

A social-only account has no password. To let that person also sign in with email and password, they use the forgot password flow, which sets one.

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="collector-applications"></a>

## <img src="docs/assets/icons/truck.svg" width="30" height="30" align="top" alt=""/> Collector Applications

Customers who want to work as collectors apply inside Garbigo. They fill in a guided form, upload their documents, check their ID with the automatic document check, and submit. Administrators, Operations and Finance review everything, confirm the identity by hand, and approve, reject or return the application with one click. The applicant is emailed at every change.

### How It Works

```mermaid
sequenceDiagram
    autonumber
    actor A as Applicant
    participant S as Auth Service
    participant D as Disk storage
    actor R as Staff reviewer
    actor M as Admin

    A->>S: Save details, upload documents
    S->>D: Store each file privately
    A->>S: Submit application
    S-->>A: Email: we received it
    R->>S: Claim, open documents, verify or reject each one
    alt Something needs fixing
        R->>S: Status MORE_INFO_NEEDED with a note
        S-->>A: Email: what to fix
        A->>S: Fix and submit again
    else All verified
        R->>S: Status VERIFIED
        S-->>A: Email: verified
        M->>S: Promote to collector
        S->>S: Role changes from CLIENT to COLLECTOR
        S-->>A: Email: welcome, you are now a collector
    end
```

Applicants always see where they stand: a progress percentage, a plain-language list of what is still missing, next steps, the note from the team, and a timeline. Staff see the same application with extra tools: document viewer, per-document review, blockers that explain why an application cannot be verified yet, internal notes, and the allowed next statuses.

The full field list, every request and response, Postman steps, and error messages are in [docs/COLLECTOR_APPLICATIONS.md](docs/COLLECTOR_APPLICATIONS.md).

### Identity Check and Review

The ID document (national ID, passport, driving licence or residence permit) is checked twice.

1. The applicant runs the automatic check from the app. The service reads the photos in memory and tests that they are sharp, well lit, unedited, readable, the right kind of document, carry the applicant's name and a document number (verified against the check digits of the machine readable lines when there are any), and are not expired, and that no other person already uses the same document. Pictures are thrown away. Only the outcome is kept, never the picture and never the number. After a failure the applicant sees what to fix, and after repeated failures can ask for a hand check.
2. A team member opens the document and ticks five points: the photo matches the person, the name and number match, the document is not expired, and it looks genuine. Only then can the application become `VERIFIED`.

The automatic check cannot prove a document is genuine against a national register, so the hand review is always required. Install Tesseract on the server to switch the automatic check on; without it every document goes straight to hand review.

Staff also see flags that deserve a second look (the same ID number or payout account on another application, an ID that expires soon, no profile picture, an applicant under 18), can assign an application to a colleague, and can export the queue as CSV.

### Application Statuses

| Status | Meaning | Set by |
|---|---|---|
| `DRAFT` | Saved, not submitted yet | Applicant |
| `SUBMITTED` | Waiting for a reviewer | Applicant |
| `PROCESSING` | A staff member is reviewing | Staff, or automatically on claim or first document review |
| `MORE_INFO_NEEDED` | The applicant must fix something and submit again | Staff (note required) |
| `VERIFIED` | All required documents and details are verified | Staff |
| `ACCEPTED` | Approved. The account is now a `COLLECTOR` | Admin, Operations or Finance, through the approve action only |
| `REJECTED` | Closed. The applicant may start a new application | Admin, Operations or Finance (reason required) |
| `WITHDRAWN` | Cancelled by the applicant | Applicant |

Each uploaded document has its own review status: `PENDING`, `VERIFIED`, or `REJECTED` with a reason. An application cannot be moved to `VERIFIED` until every required document is verified.

### Required Documents

Files can be PDF, JPG, or PNG, up to 5 MB. The service checks the real file content, not just the extension.

| Always required | Required for motorised vehicles | Required for sewage exhauster services | Optional |
|---|---|---|---|
| ID document (front and back, or the passport photo page), passport-style photo, police clearance certificate | Driving licence, vehicle logbook, insurance certificate | Waste transport permit | Proof of address, up to 5 other supporting documents |

### File Storage Setup

Documents are saved as files, one sub folder per applicant. `STORAGE_MODE` in `.env` chooses where, and a restart applies the change. There is no default path; if the chosen mode is not set up, uploads are unavailable and everything else keeps working.

Local folder on the server (the default):

```properties
STORAGE_MODE=LOCAL
STORAGE_ROOT=/home/graham218/MyProjects/file-storage/Garbigo-Auth/
```

A Synology or other NAS share. Mount the share on the server first, then describe it:

```properties
STORAGE_MODE=NETWORK
STORAGE_NETWORK_PROTOCOL=SMB
STORAGE_NETWORK_HOST=192.168.1.20
STORAGE_NETWORK_SHARE=garbigo
STORAGE_NETWORK_MOUNT_PATH=/mnt/garbigo-nas
STORAGE_NETWORK_DIRECTORY=garbigo-auth
STORAGE_NETWORK_REQUIRE_MOUNT=true
```

The service never connects to the NAS itself and never mounts anything. The host and share are only used to confirm that the right share is mounted at the mount path. While `STORAGE_NETWORK_REQUIRE_MOUNT=true`, uploads and downloads are refused if the share is missing, so files never end up on the local disk by mistake. The mount check reads `/proc/self/mountinfo`, so it works on Linux only. Full details, switching steps, backup and privacy notes are in `COLLECTOR_APPLICATIONS.md`.

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="project-structure"></a>

## <img src="docs/assets/icons/folder.svg" width="30" height="30" align="top" alt=""/> Project Structure

```
src/main/java/com/garbigo/auth
├── config          # Security, Mongo, Redis, RabbitMQ, Mail, Cloudinary, ModelMapper, rate limiting
├── controller       # REST controllers: Auth, User, Social, ProfileView, Home
├── dto              # Request/response payloads
├── enums            # Application statuses, document types, vehicle and service types, ID types, payout methods
├── exception        # CustomException + global JSON error handling
├── model            # MongoDB documents: User, Token, Follow, Like, Review, ProfileView, LiveLocation, CollectorApplication
├── repository       # Spring Data MongoDB repositories
├── security         # JwtUtil, JwtFilter, TokenBlacklistService, UserDetailsServiceImpl
├── service          # Business logic: AuthService, SocialAuthService, UserService, SocialService, CollectorApplicationService, DiskStorageService, NetworkMountCheck, ...
└── util             # RateLimiter, Countries, PhoneNumbers

src/main/resources
├── application.yml
└── templates        # Thymeleaf email templates (verification, password reset, application updates)
```

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="security-highlights"></a>

## <img src="docs/assets/icons/shield.svg" width="30" height="30" align="top" alt=""/> Security Highlights

- **Stateless JWTs, but genuinely revocable.** Logging out writes the token's `jti` into a Redis denylist with a TTL equal to its remaining validity  -  no cleanup job needed, and a revoked token is rejected before signature/expiry checks even run.
- **Account status is checked before anything else.** Unverified, deactivated, and archived accounts each get a distinct, specific message on sign-in  -  deliberately more informative than a generic failure, since a legitimate owner needs to know what to do next.
- **Enumeration-conscious where it matters.** Wrong password and unknown email return the identical generic message; Spring Security's own `DaoAuthenticationProvider` behavior is relied on rather than re-implemented.
- **No plaintext secrets in source control.** Configuration is environment-variable driven end to end.
- **Consistent, human-readable error responses.** Every failure path  -  validation, business rule, or unexpected exception  -  returns clean JSON, never a raw stack trace or a leaked internal exception message.
- **Applicant documents are private.** They are saved in a private disk folder per applicant and are never shared by link. Staff open them only through the service, which checks their role on every request, and each view is logged with the staff member's id. ID numbers are masked in list views.
- **Uploads are verified by content.** The service reads the file's first bytes to confirm it really is a PDF, JPG, or PNG, enforces a size limit, and replaces the original file name with a generated one, so a renamed executable or a path trick never reaches storage.
- **Role changes need an admin.** Only an `ADMIN` can promote an applicant to `COLLECTOR`, and only from a fully verified application.
- **Passwords are BCrypt-hashed**, and social-login accounts never receive a local password at all.

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="console-and-postman"></a>

## <img src="docs/assets/icons/terminal.svg" width="30" height="30" align="top" alt=""/> Console and Postman

**Console.** Start the service and open <http://localhost:8080/console/>. It is one static page with ten themes, a live health check, an endpoint explorer built from this service's controllers and panels for the common tasks. Sign in with an account you created and the console keeps the token for every panel. Panels cover users, collectors, security events and collector applications. It also simulates the sign in, sign up and account screens of the Flutter app. A standalone copy in `test-client/auth-console.html` opens without the service running.

**Postman.** Import both files from [`postman/`](postman/): `garbigo-auth-service.postman_collection.json` and `garbigo-auth-local.postman_environment.json`. Fill in the blank credentials in the environment. They are blank on purpose and must never be committed.

**CORS.** Browser calls from any `localhost` or `127.0.0.1` port are accepted, which covers `flutter run -d web-server` and the console. Add other origins with `CORS_ALLOWED_ORIGINS` (comma separated).

**Ports used locally.**

| Service | Port |
|---|---|
| Auth | 8080 |
| Collection | 8081 |
| Messenger | 8082 |
| Wallet | 8084 |
| C2B Hakikisha | 8090 |

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="troubleshooting"></a>

## <img src="docs/assets/icons/bug.svg" width="30" height="30" align="top" alt=""/> Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| Other services answer `401` for tokens from here | Their `JWT_SECRET` differs from this one. Copy the value exactly, with no quotes |
| A token still works after logout | The other services use a different Redis. They must share this one for the revocation list |
| `Connection refused` to RabbitMQ at start | The broker is not running or `RABBITMQ_*` is wrong. Check port `5672` |
| No verification email arrives | `MAIL_*` is wrong. For Gmail use an app password, not the account password |
| `403` on `/internal/...` | The `X-Internal-Api-Key` header is missing or not equal to `INTERNAL_API_KEY` |
| Document upload says storage is unavailable | `STORAGE_ROOT` is empty or not writable. Everything else keeps working |
| Social sign in fails | The provider id or secret is empty or the redirect is not registered. See [Social login setup](#social-login-setup) |
| Cannot become admin | The address must be listed in `INITIAL_ADMIN_EMAILS` or `AUTO_ADMIN_EMAILS` and the email must be verified. Restart after editing the lists |
| `429 Too Many Requests` | The rate limit. Raise `RATE_LIMIT_REQUESTS_PER_MINUTE` for local load tests |
| Profile picture upload fails | `CLOUDINARY_*` values are wrong |

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="roadmap"></a>

## <img src="docs/assets/icons/compass.svg" width="30" height="30" align="top" alt=""/> Roadmap

- [ ] Two-factor authentication
- [ ] Refresh token support
- [ ] OpenAPI / Swagger documentation
- [ ] Automated test suite (unit + integration)

<br/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="contributing"></a>

## <img src="docs/assets/icons/git.svg" width="30" height="30" align="top" alt=""/> Contributing

1. Fork the repository and create a branch: `git checkout -b feature/short-name`.
2. Make the change and keep it small and focused. Match the style of the code around it.
3. Build before you push. For the Java services run `./mvnw -q -DskipTests compile`; for the Flutter app run `flutter analyze`.
4. Write a commit message that says what changed and why, in the imperative: `Add route optimisation to collector trips`.
5. Open a pull request against `main` and describe how you tested it.

Never commit secrets. Keep keys in `.env` files that are ignored by git, and share only the `.env.example` template.

<img src="docs/assets/divider.svg" width="100%" alt=""/>

<a id="author"></a>

## <img src="docs/assets/icons/user.svg" width="30" height="30" align="top" alt=""/> Author

**Bill Graham Peacemaker**, Nairobi, Kenya. Backend and mobile engineer building the Garbigo smart waste platform.

[![GitHub](https://img.shields.io/badge/GitHub-peacemakerbill-181717?style=flat-square&logo=github&logoColor=white)](https://github.com/peacemakerbill)

Questions, bug reports and ideas are welcome as [issues](https://github.com/peacemakerbill/garbigo_auth-service/issues).

<!-- deploy-kit:begin -->
## Deploy

Runs the same way on Coolify (self hosted), Docker Compose, Render, Heroku, Fly.io and Railway. The step by step guide is [deploy/README.md](deploy/README.md); every setting is in [deploy/env/production.env.example](deploy/env/production.env.example). To run all Garbigo services together on Coolify, use `deploy/platform` in the [garbigo-ai-service](https://github.com/peacemakerbill/garbigo-ai-service) repository.

```bash
docker compose up --build        # local
```
<!-- deploy-kit:end -->
