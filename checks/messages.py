from pathlib import Path
src=Path('src/sk/vision/assistant/MainActivity.java').read_text()
chat=src[src.index('    void buildChat()'):src.index('    /** Newest message')]
for fragment in ['hud.setOnClickListener(v->startListening()', 'mic.setOnClickListener(v -> startListening()', 'ChatPicker.show(this,pick)', 'threadVisible(chatScroll.getVisibility()', 'voiceLanding.addView(hud', 'content.addView(inputRow)', 'runCommand(t, true)', 'send.setVisibility(writing?View.VISIBLE:View.GONE)', 'mic.setVisibility(writing?View.GONE:View.VISIBLE)', 'showScreen("oci")','voiceToggleRow()', 'cancelSpeechInput();stopSpeaking()']:
    assert fragment in chat,fragment
assert 'runCommand(heard, true)' in src
assert src.count('renderHistory();threadVisible(true);')==2
print('Messages source wiring PASS')
