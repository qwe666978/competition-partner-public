# 本地开发

## 首次运行

使用 Windows、PowerShell 7、JDK 17、Maven 3.9、MySQL 8.0、Node.js 24.15 以上的 24.x 版本和 npm 11。设置 `JAVA_HOME`，将 `mvn.cmd` 放入 `PATH`。安装器默认查找 `%ProgramFiles%\MySQL\MySQL Server 8.0\bin`。也可在初始化时传入 `-JavaHome`、`-MavenPath` 和 `-MySqlBin`，分别指定 JDK 目录、Maven 命令文件和 MySQL 的 bin 目录。

按 [README](../README.md) 启动。脚本会在当前项目的 `.local/` 中创建独立 MySQL、随机凭据和私有文件目录。后端用 Flyway 自动迁移。前端通过同源的 `/api` 代理访问后端。服务仅供本机开发，不要把本地配置直接用于公网。

| 服务 | 本机地址 |
| --- | --- |
| 网页 | http://127.0.0.1:5173 |
| 健康检查 | http://127.0.0.1:8080/actuator/health |
| 接口文档 | http://127.0.0.1:8080/swagger-ui/index.html |
| MySQL | 127.0.0.1:13306 |

- 查看健康检查，返回 `UP` 后再使用网页。初始数据库没有预设账号、赛事或团队，账号用邮箱登录。仅开放成年人本机注册，年龄声明不构成身份核验。
- 普通账号可提交赛事。审核需要独立的 `MODERATOR` 或 `ADMIN` 账号。由本机数据库维护者核实账号后在 `user_roles` 中分配角色，同一事务递增对应用户的 `security_version`，重新登录生效。不要给普通注册用户自动授予管理员权限。
- 退出时在两个终端分别按 Ctrl+C，再执行 `./scripts/stop-local-db.ps1`。下次只要启动后端和前端。依赖锁文件变化时重新运行 `npm ci`。
- 如果端口被占用，先确认正在运行的程序，避免同时启动多个副本。初始化中断时先检查 `.local/mysql-error.log` 与目录权限。保留已有数据和 `environment.pending.json`，不要用重新初始化覆盖原目录。

## 隐私与可选服务

应用库为 `competition_partner`，浏览器回归库为 `competition_partner_test`。测试材料和用户材料分开存放。不要提交 `.local/`、密钥、数据库备份、上传文件或浏览器跟踪记录。

在线助手和邮件服务默认关闭。助手只从后端环境获取 `DEEPSEEK_API_KEY`。启用时同时设置 `ASSISTANT_ENABLED=true`、`ASSISTANT_MODEL`、`ASSISTANT_INPUT_CNY_PER_MILLION`、`ASSISTANT_OUTPUT_CNY_PER_MILLION` 和 `ASSISTANT_PRICE_VALID_UNTIL`。费率按每百万 token 的人民币价格上限填写，截止日期为今天起 31 天内的 `YYYY-MM-DD`。先核对服务商的模型和计价，再启动后端。不把密钥写入代码、命令历史或任何 `VITE_*` 变量。

## 测试

- 前端在 `frontend/` 执行 `npm run lint`、`npm run format:check`、`npm run typecheck`、`npm test`、`npm run build`、`npm audit`。
- 后端在 `backend/` 执行 `mvn test`。完整集成测试需要独立 MySQL 和指定端口，具体命令、隔离数据库与 OSV 依赖检查见 [CI](../.github/workflows/ci.yml)。不要对应用库直接运行集成测试。
- 浏览器回归请使用全新副本。完成初始化和 `npm ci` 后，关闭普通开发服务器，在项目根目录执行 `./scripts/start-backend.ps1 -BrowserTests`，等待 18080 端口的健康检查返回 `UP`。在另一个 PowerShell 7 终端执行以下命令。

```powershell
$env:CP_BROWSER_TEST = '1'
./scripts/setup-local-reviewer.ps1
./scripts/setup-local-reviewer.ps1 -AppealReviewer
Start-Sleep -Seconds 60
cd frontend
npm run test:e2e -- --forbid-only
```

Windows 默认使用已安装的 Edge。CI 使用与锁文件匹配的 Playwright Chromium。等待一分钟是为了避开注册限流。脚本只为测试库创建随机审核账号。浏览器测试自行启动 5173 端口的前端，使用 18080 端口的后端。部分显示状态测试使用受控响应，助手集成测试使用受控模型，不会验证外部付费服务。

## 许可

原创代码采用 [MITNC-1.0](../LICENSE)。该许可包含针对 Anthropic 的限制。第三方依赖保留各自的许可证。
