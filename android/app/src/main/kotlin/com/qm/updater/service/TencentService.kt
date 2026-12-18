package com.qm.updater.service

import com.qm.updater.data.tencent.TencentRequest
import com.qm.updater.data.tencent.TencentResponse
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

interface TencentService {

    /** 应用宝只提供逐包查询接口（实测不支持批量），调用方必须自行限流限量。 */
    @POST("wechat-apkinfo")
    suspend fun info(@Body body: TencentRequest): TencentResponse

    /** 应用宝搜索页（sj.qq.com 的 Next.js 页面，需浏览器 UA）。 */
    @GET
    suspend fun searchPage(
        @Url url: String,
        @Header("User-Agent") userAgent: String
    ): ResponseBody
}