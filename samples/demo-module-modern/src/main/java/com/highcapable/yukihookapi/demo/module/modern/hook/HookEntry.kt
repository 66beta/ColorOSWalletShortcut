/*
 * YukiHook - A modern hook API and Xposed module solution.
 * Copyright (C) 2019 HighCapable
 * https://github.com/HighCapable/YukiHook
 *
 * Apache License Version 2.0
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * This file is created by fankes on 2022/2/9.
 */
package com.highcapable.yukihookapi.demo.module.modern.hook

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ParceledListSlice
import android.content.pm.ShortcutInfo
import android.graphics.drawable.Icon
import com.highcapable.yukihookapi.annotation.xposed.InjectYukiHookWithXposed
import com.highcapable.yukihookapi.hook.factory.configs
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.factory.field
import com.highcapable.yukihookapi.hook.factory.method
import com.highcapable.yukihookapi.hook.log.YLog
import com.highcapable.yukihookapi.hook.param.PackageParam
import com.highcapable.yukihookapi.hook.type.java.BooleanType
import com.highcapable.yukihookapi.hook.xposed.proxy.IYukiHookXposedInit

@InjectYukiHookWithXposed
class HookEntry : IYukiHookXposedInit {

    companion object {
        private const val TARGET_PKG = "com.finshell.wallet"
        private const val TARGET_ACTIVITY = "com.nearme.wallet.nfc.ui.NfcConsumeActivity"
        private const val SHORTCUT_ID = "custom_nfc_consume_shortcut"
        private const val SHORTCUT_LABEL = "支付"
    }

    override fun onInit() = configs {
        debugLog {
            tag = "WalletShortcutHook"
            isEnable = true
        }
    }

    override fun onHook() = encase {
        loadSystem {
            hookActivityExported()
            hookLauncherShortcuts()
        }
    }

    private fun PackageParam.hookActivityExported() {
        val parsedActivityImplClass = "com.android.internal.pm.pkg.component.ParsedActivityImpl".toClassOrNull()
        if (parsedActivityImplClass != null) {
            parsedActivityImplClass.method {
                name = "setExported"
                param(BooleanType)
            }.hook {
                before {
                    val className = instance.javaClass.method {
                        name = "getName"
                        emptyParam()
                    }.get(instance).string()

                    if (className == TARGET_ACTIVITY) {
                        val pkgName = instance.javaClass.method {
                            name = "getPackageName"
                            emptyParam()
                        }.get(instance).string()

                        if (pkgName == TARGET_PKG) {
                            args(0).setTrue()
                            YLog.info("已强制放行 $TARGET_ACTIVITY 的 exported 属性")
                        }
                    }
                }
            }
        } else {
            YLog.warn("未找到 ParsedActivityImpl")
        }
    }

    private fun PackageParam.hookLauncherShortcuts() {
        val launcherAppsImplClass = "com.android.server.pm.LauncherAppsService\$LauncherAppsImpl".toClassOrNull()
        launcherAppsImplClass?.method {
            name = "getShortcuts"
        }?.hook {
            after {
                val targetPackage = args.firstOrNull { it is String && it == TARGET_PKG } as? String
                    ?: return@after

                val context = instance.javaClass.field {
                    name = "mContext"
                }.get(instance).cast<Context>() ?: return@after

                @Suppress("UNCHECKED_CAST")
                val slice = result as? ParceledListSlice<ShortcutInfo> ?: return@after
                val list = slice.list?.toMutableList() ?: mutableListOf()

                if (list.none { it.id == SHORTCUT_ID }) {
                    val customShortcut = buildWalletShortcut(context, targetPackage)
                    if (customShortcut != null) {
                        list.add(0, customShortcut)
                        result = ParceledListSlice(list)
                        YLog.info("成功为 $targetPackage 注入快捷方式: $SHORTCUT_LABEL")
                    }
                }
            }
        }
    }

    private fun buildWalletShortcut(context: Context, pkgName: String): ShortcutInfo? {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                component = ComponentName(pkgName, TARGET_ACTIVITY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }

            val icon = try {
                val appInfo = context.packageManager.getApplicationInfo(pkgName, 0)
                if (appInfo.icon != 0) {
                    Icon.createWithResource(pkgName, appInfo.icon)
                } else {
                    Icon.createWithResource(context, android.R.drawable.ic_menu_send)
                }
            } catch (_: Throwable) {
                Icon.createWithResource(context, android.R.drawable.ic_menu_send)
            }

            ShortcutInfo.Builder(context, SHORTCUT_ID)
                .setShortLabel(SHORTCUT_LABEL)
                .setLongLabel(SHORTCUT_LABEL)
                .setIcon(icon)
                .setIntent(intent)
                .build()
        } catch (e: Throwable) {
            YLog.error("构建 ShortcutInfo 失败", e)
            null
        }
    }
}
