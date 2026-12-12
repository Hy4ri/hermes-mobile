# Security Policy

## Supported Versions

Only the latest release of **Hermes Mobile** receives security updates. Please update to the most recent version before reporting an issue.

| Version | Supported |
| ------- | --------- |
| 4.7.x (latest) | Yes |
| < 4.7.0 | No |

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues.**

Instead, report them privately using GitHub's Private Vulnerability Reporting:

- [Report a vulnerability on GitHub](https://github.com/Hy4ri/hermes-mobile/security/advisories/new)

To help us investigate and resolve the issue quickly, please include:

- A clear description of the vulnerability and its potential impact.
- Step-by-step instructions to reproduce the issue (or a proof of concept).
- The affected app version, Android version, and device model (if relevant).
- Any suggested fix or mitigation, if you have one.

## Response & Disclosure

- We aim to acknowledge receipt of your report within 72 hours.
- We will keep you updated as we investigate and prepare a fix.
- Please allow reasonable time for a patch to be released before disclosing the vulnerability publicly.

## Scope

**In scope:**
- The `hermes-mobile` Android application (credential/token storage, network and WebSocket handling, local storage, deep links/intents, and release signing).

**Out of scope:**
- Vulnerabilities in self-hosted backends or upstream projects (such as `hermes-agent` or `hermes-webapp`); please report those to their respective repositories.
- Issues that require physical access to an unlocked device or rooted/compromised environments without a broader app-level flaw.
