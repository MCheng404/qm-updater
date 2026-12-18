package com.qm.updater.service

import com.qm.updater.data.apkmirror.AppExistsRequest
import com.qm.updater.data.apkmirror.AppExistsResponse
import com.qm.updater.BuildConfig
import com.qm.updater.domain.AppIdentity
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST


interface ApkMirrorService {

    @Headers(
        "User-Agent: " + AppIdentity.USER_AGENT_PREFIX + BuildConfig.VERSION_NAME,
        "Authorization: Basic YXBpLWFwa3VwZGF0ZXI6cm01cmNmcnVVakt5MDRzTXB5TVBKWFc4",
        "Content-Type: application/json"
    )
    @POST("/wp-json/apkm/v1/app_exists/")
	suspend fun appExists(
        @Body request: AppExistsRequest
    ): AppExistsResponse

}
