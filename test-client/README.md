# Auth service console

One HTML page for trying the Auth service by hand and for seeing the sign in, sign up and account screens of the Flutter app. There is nothing to install and no build step. It talks to a running service with `fetch` and keeps what you type, such as the address and the theme, in your browser only.

![The Auth service console](../docs/assets/console.png)

```bash
# start the service first, see ../README.md
cd test-client
python3 -m http.server 5500
# open http://localhost:5500/auth-console.html
```

The service accepts every `localhost` origin in development, so any local port works. The address box on the Overview page defaults to `http://localhost:8080`. Change it to point at another server.

The same page is served by the service itself at <http://localhost:8080/console/>. This copy exists so you can open it without starting the service first, or point it at a deployed one.

## What is in it

| Page | What you can do |
| --- | --- |
| Overview | Health and latency, route counts, quick start, and the addresses the page talks to. |
| Sign in | The split sign in card as the app shows it: email and password, sign up, forgot password, resend the activation mail, and Google, GitHub and Facebook. The three social buttons ask for the token or code your app received and post it to `/auth/social/...`. |
| Frontend | The account screen with your sessions, trusted devices and recent security events. |
| Live panels | Read-only views of the common calls, filled from the running service. |
| Explorer | Send any route. Path and query parameters get their own boxes and your token is attached for you. Copy a request as `curl`. |
| Endpoints | Every route found in the controllers, with its verb, roles and whether it is open. |
| Themes | Ten looks with their own animated pattern, type and corners. The same ten as the Flutter app. |

The terminal along the bottom logs every request the page makes.

## Themes

Mintwave, Citrus Grove, Nimbus, Peony Rush, Dune Glow, Night Bloom, Deep Current, Voltage, Cinder Glow and Aurora Veil. Each pairs a palette with a moving pattern drawn on a canvas (waves, honeycomb, contours, bubbles, dunes, stars, flow lines, circuit traces, embers and aurora). Animation stops when the system asks for reduced motion.
