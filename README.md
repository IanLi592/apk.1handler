# APK.1 Handler

微信收到的APK文件会自动增加`.1`后缀，导致无法直接安装。本应用通过Android的"打开方式"功能接收这些文件，自动去除后缀并调用系统安装器进行安装。

## 功能特性

- 只接收真正的APK：文件名必须是 `.apk` 或微信改名产生的 `.apk.1`；文件名以 `.1` 结尾时，还要来源声明 MIME 是 APK 才处理
- 去除`.1`后缀并复制副本，复制后按内容校验（必须是含 `AndroidManifest.xml` 的 zip）才放开安装按钮
- 调用系统安装器安装APK；缺少"安装未知应用"权限时会自动跳转设置页，授权返回后继续安装
- 简洁易用的界面

## 使用方法

1. 在微信中打开APK文件
2. 选择"打开方式" → 本应用
3. 点击安装按钮（首次会请求"安装未知应用"权限，授权后自动继续）

副本写入应用自己的缓存目录，安装完成前不要清除应用数据；启动时会自动清理一小时前遗留的历史副本。

## 权限说明

- `REQUEST_INSTALL_PACKAGES` - 拉起系统安装器所需

不需要读写外部存储的权限：源文件通过调用方授予的 URI 临时权限读取，副本只落在应用私有目录，Android 13 上 `READ/WRITE_EXTERNAL_STORAGE` 也已废弃。

## 开发环境

- Android Studio Arctic Fox+
- Gradle 8.0 / AGP 8.1.0 / JDK 17
- compileSdk 33 / minSdk 21 / targetSdk 33

## 构建

```bash
gradle --offline testDebugUnitTest assembleDebug   # 8 条 FileUtils 守卫测试 + 产出 debug APK
```

## 安装

1. 克隆项目
2. 在Android Studio中打开
3. 运行到设备或模拟器

## 许可证

MIT License
