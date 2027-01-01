# 正式签名和升级

## 正常发布：推送 main

- 合入前核对业务变化、`versionCode` 和 `versionName`。保持包名 `com.hongtai.qimao`、原签名、数据库和备份兼容。UI 变更需针对同一提交执行独立的 `Android regression tests`；它不属于推送打包流程。
- `Android` 工作流限定仓库 `vip772/htqm`，仅由 `main` 推送触发。`android-release` 环境只允许 `main` 分支，无人工审批。**可写入 main 的人可以改变签名流程**，务必限制写权限，重点审查工作流、Gradle 配置、依赖和构建脚本。不要为外部 PR 或手动传入的 APK 提供签名。
- 环境 Secrets 为 `HTQM_KEYSTORE_BASE64`（现有 PKCS12 签名库的 Base64）和 `HTQM_KEYSTORE_PASSWORD`（库和别名 `htqm-release` 的口令）。仅签名步骤注入，临时密钥库位于工作区外并在退出时清理；口令通过环境变量传给 Gradle，不写入属性文件。签名步骤禁用构建缓存和配置缓存。
- 先做业务测试与 Lint，再由 Android Gradle Plugin 直接签出 Release。签名失败不降级。只允许一个正式 APK，核验包名、入口、权限、非调试、对齐、v2/v3 和与 1.0.0 一致的唯一证书。通过后以 `宏泰汽贸-版本号.apk` 单文件上传 Actions，保留 30 天；不发布 AAB、调试、测试、未签名包或 ZIP。
- 1.0.0 正式证书 SHA-256（公开指纹，**不是 APK 文件摘要**）：`e2d73ed0f7acf21d07ad2cc779d46f329f7dedc3116ba849ce28c0f1cf58d127`。下载后可用 `scripts/check-apk.sh /绝对路径/正式包.apk --official` 复查。

## 1.0.2 升级与回退边界

- 数据库 1 → 2 仅新增 `visit_photos` 表，以 `(visit, slot)` 索引，随进店级联删除。覆盖升级不改变原客户、进店和任务。
- 从本版起写入 `HTQM02` 流式备份。保留 `HTQM01` 读取路径（原格式的 16 MiB 限制只适用于旧文件）。恢复在事务中校验引用、图片大小、顺序及认证结尾，失败回滚。
- 降级前请注意：旧版本既不支持新版数据库，也不能恢复 `HTQM02` 文件。升级前保留一份原版备份，切勿卸载清数据。

## 可选：可信本机离线签名（非自动发布流程）

1. 使用可信源码、JDK 17、Android SDK 36。确认上一版包名 `com.hongtai.qimao` 不变，递增 `versionCode` 和 `versionName`，保留数据库和备份兼容。运行 README 中的验证。
2. 使用未设置 `HTQM_RELEASE_STORE` 的本地环境，执行 `./gradlew :app:assembleRelease`。不要安装 `app-release-unsigned.apk`，它还没有签名。
3. 在本机设置 `HTQM_KEYSTORE` 和 `HTQM_PASSFILE`，它们分别指向仓库外的 PKCS12 签名库（别名 `htqm-release`）与口令文件的**绝对路径**，不是密码本身。文件仅允许所有者读取。只使用已有同一把密钥，不要重复生成。
4. 执行 `scripts/sign-release.sh /绝对路径/未使用的文件名.apk`。默认查找 `$ANDROID_HOME/build-tools/36.0.0`，在特殊架构主机可设置 `ZIPALIGN`、`AAPT2` 指向匹配的 SDK 工具。脚本拒绝仓库内的密钥、输出和已存在的目标文件。
5. 执行 `scripts/check-apk.sh /绝对路径/已签名的文件名.apk --official` 及 `apksigner verify --verbose --print-certs`，与上次正式版核对证书 SHA-256。只向获准用户分发已验证的成品，不能分发密钥、口令或业务资料。

生产密钥和密码必须分别安全备份到离线位置，并确认可恢复。密钥丢失可能使原应用无法覆盖升级；不能用新签名覆盖旧安装。升级前先在应用内加密备份，禁止以卸载、清空数据作为更新方式。不要在聊天、终端命令行参数、公开仓库或 CI 中打印签名口令。
