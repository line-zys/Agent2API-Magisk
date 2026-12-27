# 仓库协作规则

## Fork 与远程仓库

- 允许把别人的项目 Fork 到我的 GitHub 账号（`line-zys`）。
- 只操作自己的 fork（`origin`，`https://github.com/line-zys/Agent2API-Magisk.git`），严禁操作 `upstream`。
- 禁止添加、配置或使用 `upstream` remote；禁止向 `upstream` 或任何非 `origin` 的远程推送、拉取或发起写操作。
- 禁止根据 `UPSTREAM` 文件添加 `upstream` remote，或对上游仓库执行任何写操作。

## GitHub 操作限制

禁止执行以下命令（无论带什么参数）：

- `gh pr create*`
- `gh issue create*`
- `gh pr comment*`
- `gh issue comment*`
- `gh pr review*`
- `gh pr merge*`
- `gh api` 的 POST / PATCH / PUT / DELETE 写请求（`gh repo fork` 除外）

禁止向上游或任何仓库提交 PR、Issue、评论、Review，禁止合并。本地 `/usr/local/bin/gh` 包装脚本与 Git `pre-push` hook 会强制拦截上述操作。

## 初始化

- 进入仓库后执行：`git config core.hooksPath .githooks`

## 完成后的提交与推送

- 完成后只 `commit` 并 `push` 到 `origin` 的当前分支或新建分支。
- 只汇报：改动文件、commit hash、推送到的 `origin` 分支名。
