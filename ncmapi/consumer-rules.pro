# Keep the small DTOs and their generated serializers; credentials are never logged.
-keep class local.salt.netease.ncmapi.session.StoredSession { *; }
-keep class local.salt.netease.ncmapi.session.StoredSession$* { *; }
-keep class local.salt.netease.ncmapi.session.EncryptedEnvelope { *; }
-keep class local.salt.netease.ncmapi.session.EncryptedEnvelope$* { *; }
-keep class local.salt.netease.ncmapi.model.SearchHistoryEntry { *; }
-keep class local.salt.netease.ncmapi.model.SearchHistoryEntry$* { *; }
