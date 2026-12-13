# Compose / miuix 反射兜底：先只保留必要项，靠实测验证
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontwarn org.jetbrains.annotations.**

# Compose runtime 依赖 some reflection on @Composable lambdas
-keep class androidx.compose.** { *; }
-keep class org.jetbrains.compose.** { *; }
-keep class top.yukonga.miuix.** { *; }

# Kotlin 协程
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlinx.coroutines.**
