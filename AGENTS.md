# 仓库协作规则

## 仓库协作规则

- 初始化环境时执行 `git config core.hooksPath .githooks`。

## 远程仓库

- 只允许操作 `origin`（当前账号的 fork），禁止添加或使用 `upstream`。
- 不要执行任何针对 `upstream` 的 fetch、pull、push 或其他操作。
- 禁止根据 `UPSTREAM` 文件添加 `upstream` remote 或对上游执行任何写操作。

## GitHub 操作限制

- 禁止执行 `gh pr create`、`gh issue create`、`gh pr comment`、`gh pr review`。
- 禁止通过 `gh api` 对任何仓库发写请求。

## 完成后的提交与推送

- 改完代码后，只 `commit` 并 `push` 到 `origin` 的当前分支或新建分支。
- 不创建 PR / Issue。
- 每次完成任务只汇报：改了哪些文件、commit hash、push 到的 `origin` 分支名。
