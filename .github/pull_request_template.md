## 📋 变更概述 / Summary

<!-- 请简述本 PR 解决的问题或新增的能力 -->

## ✅ 检查清单 / Checklist

- [ ] 已运行 `./gradlew :app:testDebugUnitTest --tests "com.example.CoreLogicUnitTest"` 且全部通过
- [ ] 已运行 `./gradlew :app:compileDebugKotlin` 无编译错误
- [ ] 如涉及金额运算，已使用 `MoneyMath.roundCents` 并保证数据库原子事务 (`withTransaction`)
- [ ] 如涉及 UI 改动，在深色模式与浅色模式下均验证了对比度与液态玻璃效果
- [ ] 未提交任何本地密钥（`.env`、`google-services.json`、`*.jks`、`debug.keystore`）
