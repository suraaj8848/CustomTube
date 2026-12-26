pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
rootProject.name = "CustomTube"
include(":app")
// The engine that talks to YouTube (SmartTube, in the phone version of NewTube). Versions: engine/VERSIONS.txt
val engine = file("engine")
include(":mediaserviceinterfaces", ":youtubeapi", ":sharedutils", ":sharedtests", ":j2v8")
project(":mediaserviceinterfaces").projectDir = engine.resolve("MediaServiceCore/mediaserviceinterfaces")
project(":youtubeapi").projectDir = engine.resolve("MediaServiceCore/youtubeapi")
project(":sharedutils").projectDir = engine.resolve("SharedModules/sharedutils")
project(":sharedtests").projectDir = engine.resolve("SharedModules/sharedtests")
project(":j2v8").projectDir = engine.resolve("SharedModules/j2v8")
