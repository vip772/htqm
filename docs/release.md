# 正式签名和升级

1. 使用可信源码、JDK 17、Android SDK 36。确认上一版包名 `com.hongtai.qimao` 不变，递增 `versionCode` 和 `versionName`，保留数据库和备份兼容。运行 README 中的验证。
2. 构建 `./gradlew :app:assembleRelease`。不要安装 `app-release-unsigned.apk`，它还没有签名。
3. 在本机设置 `HTQM_KEYSTORE` 和 `HTQM_PASSFILE`，它们分别指向仓库外的 PKCS12 签名库（别名 `htqm-release`）与口令文件的**绝对路径**，不是密码本身。文件仅允许所有者读取。只使用已有同一把密钥，不要重复生成。
4. 执行 `scripts/sign-release.sh /绝对路径/未使用的文件名.apk`。默认查找 `$ANDROID_HOME/build-tools/36.0.0`，在特殊架构主机可设置 `ZIPALIGN`、`AAPT2` 指向匹配的 SDK 工具。脚本拒绝仓库内的密钥、输出和已存在的目标文件。
5. 执行 `scripts/check-apk.sh /绝对路径/已签名的文件名.apk` 及 `apksigner verify --verbose --print-certs`，与上次正式版核对证书 SHA-256。只向获准用户分发已验证的成品，不能分发密钥、口令或业务资料。

生产密钥和密码必须分别安全备份到离线位置，并确认可恢复。密钥丢失可能使原应用无法覆盖升级；不能用新签名覆盖旧安装。升级前先在应用内加密备份，禁止以卸载、清空数据作为更新方式。不要在聊天、终端命令行参数、公开仓库或 CI 中打印签名口令。
