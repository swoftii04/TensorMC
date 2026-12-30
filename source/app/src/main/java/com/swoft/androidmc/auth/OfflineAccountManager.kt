package com.swoft.androidmc.auth

import com.swoft.androidmc.nativebridge.NativeCore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class OfflineAccountManager {
    fun addOfflineAccount(username: String): Boolean {
        val clean = username.trim().take(16)
        if (clean.isBlank()) return false
        val uuid = UUID.nameUUIDFromBytes("OfflinePlayer:$clean".toByteArray()).toString().replace("-", "")
        val account = JSONObject().apply {
            put("type", "Offline")
            put("active", true)
            put("profile", JSONObject().apply {
                put("id", uuid)
                put("name", clean)
                put("skin", JSONObject().apply {
                    put("id", "")
                    put("url", "")
                    put("variant", "CLASSIC")
                })
                put("capes", JSONArray())
            })
            put("entitlement", JSONObject().apply {
                put("ownsMinecraft", false)
                put("canPlayMinecraft", true)
            })
        }
        return NativeCore.upsertAccountV3(account)
    }
}
