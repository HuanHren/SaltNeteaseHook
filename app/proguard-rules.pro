# Keep the module boundary and all its direct business code. R8 still removes unused
# dependency code; reflection, Xposed hooks, AIDL and serialized state stay compatible.
-keep class local.salt.netease.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
