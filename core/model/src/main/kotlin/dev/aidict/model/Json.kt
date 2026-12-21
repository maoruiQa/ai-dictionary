package dev.aidict.model

import kotlinx.serialization.json.Json

/** 全项目统一的 JSON 配置：忽略未知字段，省略默认值，便于数据格式向前兼容。 */
val AppJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
    isLenient = true
}
