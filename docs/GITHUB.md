# GitHub repository and deployment guide

## 1. Publish the repository

GitHub stores and versions source code; it does not automatically host a database-backed Spring Boot service. You can publish code and CI without making the application public on the internet.

Before publishing:
- Extract TaskForge and run it locally.
- Check .gitignore and make sure no personal data, real passwords or access tokens are present.
- Add a screenshot or a short demonstration recording after testing on your machine if you want.
- Verify the README and choose whether to include an open-source license. This archive does not select a license for you.

Create a new empty GitHub repository named `TaskForge`. Do not initialise it with a README on GitHub if you use this procedure (the project already includes one).

In a terminal inside TaskForge:

```bash
git init
git add .
git status
git commit -m "Initial TaskForge implementation"
git branch -M main
git remote add origin https://github.com/YOUR_USERNAME/TaskForge.git
git push -u origin main
```

Replace YOUR_USERNAME with your actual GitHub account, and authenticate using Git Credential Manager, GitHub CLI or SSH according to your setup. Never commit a token or password. If `git status` shows node_modules, target, dist, or .env, fix that before committing.

To push subsequent improvements:

```bash
git add .
git commit -m "Describe the feature or fix"
git push
```

The `.github/workflows/ci.yml` file automatically runs backend unit/container integration tests, frontend TypeScript/Vite build, and Compose end-to-end smoke validation on pushes to main/master or pull requests. View the Actions tab. A green run on GitHub is evidence that those checks passed in CI. Do not claim that before seeing the actual results.

## 2. Local demo vs internet hosting

For placements, a clean GitHub repository, a short video and a repeatable local Docker demonstration can be enough. You can also run TaskForge on a server using Compose, but this template binds every public host port to localhost and has **no application authentication**. It is not ready for unrestricted public deployment.

Before exposing any frontend/API publicly:
- Add authenticated users and authorisation.
- Rotate demo credentials; use secret management.
- Put the dashboard behind a TLS reverse proxy and appropriate authentication.
- Keep PostgreSQL, Redis and AMQP private to internal networking; do not expose broker management to the internet.
- Add request and resource limits, log/data retention, backups, alerts and security review.
- Decide which task types are legitimate and protect sensitive payloads.
- Replace the single-node infrastructure with appropriate managed or replicated services if you need availability.

GitHub Pages serves static content; a static frontend alone cannot run TaskForge workers or store jobs. A free-tier host may sleep, have quotas, or not support long-lived RabbitMQ/Redis workers. Do not assume a permanent free public stack. Use local Docker or a private server demo first, then select a hosting provider based on its actual current terms and requirements.
