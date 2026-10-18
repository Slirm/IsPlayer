# 正式 Release 打包

1. 将根目录 `keystore.properties.example` 复制为 `keystore.properties`，填写已有密钥路径、密钥库密码及别名。
2. 路径使用正斜杠，例如 `E:/AndroidKey/isplayer-key`。密钥密码与密钥库密码相同可留空 `keyPassword`。
3. 使用 JDK 21，在项目根目录执行 `./gradlew assembleRelease testDebugUnitTest`。
4. 正式签名产物为 `app/build/outputs/apk/release/app-release.apk`，由用户手动安装；不会通过 ADB 安装测试组件。

`keystore.properties` 已被 Git 忽略，不能提交真实密码或密钥文件。未填写签名时，Release 构建会明确失败，避免把未签名 APK 当成正式安装包。

工程保留独立的 `performance` 构建类型，使用测试签名。正式 Release 使用 `keystore.properties` 配置的证书，与测试签名不同，不能直接覆盖测试签名安装。
