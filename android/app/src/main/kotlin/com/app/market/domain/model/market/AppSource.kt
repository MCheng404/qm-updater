package com.app.market.domain.model.market

/** 同步自 AppMarket 的来源标识；本工程只保留来源枚举常量，UI 仍使用 QM 自己的 Source 体系。 */
enum class AppSource(val token: String) {
    XIAOMI("xiaomi"),
    VIVO("vivo"),
    WANDOUJIA("wandoujia"),
    OPPO("oppo"),
    SAMSUNG("samsung"),
    HONOR("honor"),
    HUAWEI("huawei"),
    TAPTAP("taptap"),
    GOOGLE("google"),
    COOLAPK("coolapk"),
    KUAIBAO("kuaibao"),
    APPCHINA("appchina"),
    TENCENT("tencent"),
    BOX7723("box7723"),
    FDROID("fdroid"),
    APKPURE("apkpure"),
    APTOIDE("aptoide"),
    GITHUB("github"),
    LSPOSED("lsposed"),
    GITLAB("gitlab"),
}
