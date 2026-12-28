set -eu
mkdir -p tmp-tests
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -cp build/classes -d tmp-tests checks/*.java
for t in sk.vision.assistant.TestRotation sk.vision.assistant.TestWeatherQuery sk.vision.assistant.TestModels sk.vision.assistant.TestModelHealth sk.vision.assistant.TestOfflineRouting sk.vision.assistant.TestAgentPlan sk.vision.assistant.TestCerebroCore sk.vision.assistant.TestBrief sk.vision.assistant.TestPizza TestWakeChoice TestWakeVision TestPlans TestDelivery TestFlow TestModules TestMemory TestCorpus TestVision TestLocal TestPhotos TestWebsiteProjectEngine TestWebsiteToolEngine TestWebsiteToolIntegration TestStudioPro; do java -cp build/classes:tmp-tests "$t"; done
java -cp build/classes:tmp-tests TestComponents "$(mktemp -d)"
java -cp build/classes:tmp-tests TestArt "$(mktemp -d)"
tmp=$(mktemp -d)
java -cp build/classes:tmp-tests TestStudioEditor "$tmp" write
java -cp build/classes:tmp-tests TestStudioEditor "$tmp" reopen
