# Security Policy

## Supported Versions

| Version | Supported |
| :--- | :--- |
| `1.0.x` | Yes |

## Reporting a Vulnerability

If you discover a security vulnerability in **X-Server Pro**, please **do not** open a public issue with exploit details.

Instead, report it privately via **GitHub Security Advisories** (**Security → Report a vulnerability** on the repository page) with:
- A clear description of the issue and affected endpoint or component
- Steps to reproduce (and proof-of-concept if safe to share)
- Android version and network configuration (Wi-Fi / hotspot / VPN)
- Suggested fix or mitigation, if available

We aim to acknowledge reports promptly and coordinate a fix before public disclosure.

## Technical Security Details

For an overview of built-in controls (HttpOnly session cookies, brute-force lockout, path confinement, Read-Only / Upload-Only isolation) and known limitations (plain HTTP on LAN), see [docs/SECURITY.md](docs/SECURITY.md).
