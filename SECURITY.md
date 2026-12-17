# 安全政策 / Security Policy

## 报告漏洞 / Reporting a Vulnerability

如果你发现拾光音乐（Timbre）的安全问题，请不要直接开公开 Issue。
请通过 GitHub 的私密漏洞报告功能联系维护者：
仓库页面 → Security → Report a vulnerability。

If you find a security issue in Timbre, please do not open a public issue.
Use GitHub private vulnerability reporting instead:
repository → Security → Report a vulnerability.

报告时请尽量包含：受影响版本、复现步骤、影响范围。
请勿在报告中附带账号密码、Cookie、令牌等凭据；日志请先脱敏。

Please include the affected version, reproduction steps and impact.
Do not include passwords, cookies or tokens; redact logs before sharing.

## 支持版本 / Supported Versions

只对最新正式版提供安全修复。请先更新到最新 Release 再确认问题是否仍存在。

Only the latest release receives security fixes. Please update to the
latest release and confirm the issue still reproduces before reporting.

## 凭据与签名 / Credentials and Signing

- 本仓库不存放签名密钥、令牌或密码；发布签名通过 GitHub Secrets 注入。
- 任何在聊天、日志或截图中出现过的凭据都应视为已泄露并立即轮换。

- No signing keys, tokens or passwords are stored in this repository;
  release signing credentials are injected via GitHub Secrets.
- Any credential that has appeared in chat, logs or screenshots should be
  treated as leaked and rotated immediately.
