# 贡献指南

欢迎对竞赛搭子公开版提出可复现的问题、改进文档或提交小范围修复。该仓库采用 [MITNC-1.0](LICENSE)，请先了解其授权限制。

## 报告问题

在 [Issues](https://github.com/qwe666978/competition-partner-public/issues) 中先搜索相似问题，再提交以下信息：

- 复现使用的提交 ID（`git rev-parse --short HEAD`）、操作系统及 Node.js、npm、Java、MySQL 版本。
- 从哪个页面开始、使用什么角色（游客、普通用户、队长或独立审核员）、具体操作步骤。
- 预期结果、实际结果，以及脱敏后的错误信息。
- 如果是首次安装的问题，说明执行 [本地开发指南](docs/setup.md) 的哪一步，健康检查是否返回 `UP`。

请使用合成测试账号、赛事、队伍和材料。不要上传真实用户资料、密码、API Key、完整数据库、证明材料、带会话凭据的浏览器日志或 `.local/` 下的文件。发现可能泄露敏感数据的安全问题时，不要在公开 Issue 或 PR 中贴出可直接利用的细节；优先查看仓库 Security 页面是否提供私密报告入口。

## 本地开发与验证

1. 按 [配置与测试](docs/setup.md) 安装依赖和运行项目。初始化后的数据库没有预置赛事、团队及账号，这是正常状态。
2. 在独立分支修改，保持改动聚焦；修复行为问题时尽量补充能重现问题的测试。
3. 前端改动在 `frontend/` 下执行：

   ```powershell
   npm ci
   npm run lint
   npm run format:check
   npm run typecheck
   npm test
   npm run build
   npm audit --audit-level=low
   ```

4. 后端改动在 `backend/` 下运行 `mvn test`；涉及数据库迁移、权限、业务集成时，再参考 [CI](.github/workflows/ci.yml) 使用独立 MySQL 测试环境执行相应集成测试。不要在实际使用中的应用数据库运行集成测试。
5. 改动跨越前后端或用户操作流程时，按开发指南运行相关浏览器回归。在线助手和邮件服务默认关闭；测试不需要真实付费服务凭据。不要把未运行的检查记为已通过。

## 提交 Pull Request

说明修改解决的具体问题、影响范围、验证命令及实际结果。涉及数据库或权限的变更，同时说明迁移、数据兼容和回退风险。涉及页面的变更，可附不含敏感信息的截图。

使用 [Actions](https://github.com/qwe666978/competition-partner-public/actions) 查看自动化检查结果。等待检查和维护者评审完成后再合并；没有通过的检查，不应通过删除或放宽断言掩盖。

感谢帮助提高项目的可用性和可靠性。
