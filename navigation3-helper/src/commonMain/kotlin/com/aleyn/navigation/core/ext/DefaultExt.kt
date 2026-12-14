package com.aleyn.navigation.core.ext

import com.aleyn.navigation.core.route.NavCenter
import com.aleyn.navigation.core.route.NavRegistry

/**
 * @author: Aleyn
 * @date: 2026/04/28 11:43
 * @desc: 入口扩展
 */


/**
 * 入口
 *
 * 可以多次调用：每次都会把传入的 registry 合并进已注册集合，方便多个 feature 模块各自注册。
 */
fun loadNavRegistry(vararg registry: NavRegistry) {
    NavCenter.addRegistries(registry.toSet())
}