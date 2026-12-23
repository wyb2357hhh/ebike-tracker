# Security Policy

## Supported versions

Security fixes are applied to the latest released minor version.

| Version | Supported |
| --- | --- |
| 0.2.x | Yes |
| < 0.2 | No |

## Reporting a vulnerability

Please do **not** open a public issue for vulnerabilities that could expose precise location data, credentials, exported ride files, or allow unintended data access.

Use GitHub's private vulnerability reporting:

1. Open the repository's **Security** tab.
2. Select **Report a vulnerability**.
3. Include the affected version, reproduction steps, and impact.

If private reporting is unavailable, open a minimal issue asking the maintainer for a private contact channel without including exploit details or personal data.

## Sensitive data in reports

Remove or replace:

- real GPS coordinates and route files;
- device serial numbers and unique identifiers;
- exported ZIP files from daily rides;
- AMap keys, signing keys, tokens, or `local.properties`.

The project does not operate a backend that stores ride data. Most security-relevant reports will concern on-device data handling, exported archives, or dependency issues.