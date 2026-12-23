# 参与贡献

感谢参与“弯道记录”。这个项目优先考虑可解释的算法、可复现的测试和本地数据安全。

## 开发流程

1. Fork 项目并从 `main` 创建分支。
2. 修改代码，保持变更范围清晰。
3. 添加或更新单元测试。
4. 本地执行：

```bash
./gradlew testDebugUnitTest lintDebug
```

5. 提交 Pull Request，描述行为变化、测试方式和已知限制。

## 代码风格

- 使用 Kotlin 官方代码风格。
- Compose 页面尽量拆分纯展示组件和状态逻辑。
- 分析算法应保持确定性，便于用固定轨迹数据测试。
- 不要把界面文案、阈值和算法含义混在一起；新增阈值应说明单位和取值理由。
- 不引入自有后端、广告或非必要追踪 SDK。

## 测试

- `app/src/test/.../CornerDetectorTest.kt`：转弯方向、持续时间、GPS 噪声与误识别。
- `app/src/test/.../MetricsTest.kt`：窗口、弯道指标和评分行为。

修复算法问题时，请优先构造一个会失败的最小测试，再修改实现。

## 隐私与安全

- 不要提交 `local.properties`、签名文件、AMap Key、Token 或个人骑行导出。
- Issue、截图和测试数据中的真实轨迹应做模糊化、裁剪或替换。
- 新增依赖前请确认许可证、维护状态和权限需求。
- 涉及安全问题时按 [SECURITY.md](SECURITY.md) 私下报告。

## Pull Request 检查项

- [ ] 功能在 Android 10+ 的合理设备环境中可用
- [ ] `testDebugUnitTest` 和 `lintDebug` 通过
- [ ] 没有新增硬编码密钥或个人信息
- [ ] 用户可见行为变化已更新 README 或 CHANGELOG
- [ ] 新增第三方资源已记录在 `THIRD_PARTY_NOTICES.md`