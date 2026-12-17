package com.mslstudio.common.ads

import android.content.Context
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration

/**
 * Track B (유아용 앱) 전용 AdMob 초기화 매니저
 * - 반드시 Application.onCreate() 또는 첫 광고 요청 이전에 호출
 * - Google Play 가족 정책(Families Policy) 준수: 아동 대상 + 최대 등급 G 강제
 */
object KidsAdMobManager {

    fun initializeForKids(context: Context, onReady: () -> Unit = {}) {
        val kidsConfig = RequestConfiguration.Builder()
            .setTagForChildDirectedTreatment(
                RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_TRUE
            )
            .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G)
            .build()

        MobileAds.setRequestConfiguration(kidsConfig)
        MobileAds.initialize(context) {
            onReady()
        }
    }
}
