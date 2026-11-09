package com.tankarena;

import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/** Loads the game's small local WAV effects and safely tolerates unavailable audio devices. */
final class GameAudio {
    private final Map<String, Clip> effects = new HashMap<>();
    private Clip music;
    private boolean soundEffectsEnabled = true;
    private boolean musicEnabled = true;
    private double masterVolume=0.7,musicVolume=0.7,effectsVolume=0.7;

    GameAudio() {
        effects.put("click", load("/audio/click.wav"));
        effects.put("fire", load("/audio/fire.wav"));
        effects.put("impact", load("/audio/impact.wav"));
        effects.put("explosion", load("/audio/explosion.wav"));
        for(String result:new String[]{"victory","defeat","draw"})effects.put(result,load("/audio/"+result+".wav"));
        music = load("/audio/music.wav");
        updateMusic();
    }

    boolean areSoundEffectsEnabled() { return soundEffectsEnabled; }
    boolean isMusicEnabled() { return musicEnabled; }
    boolean supportsVolume() {
        return (music!=null && music.isControlSupported(FloatControl.Type.MASTER_GAIN))
                || effects.values().stream().anyMatch(c->c!=null && c.isControlSupported(FloatControl.Type.MASTER_GAIN));
    }
    void setVolumes(double master,double musicLevel,double effectsLevel) {
        masterVolume=master;musicVolume=musicLevel;effectsVolume=effectsLevel;
        setGain(music,masterVolume*musicVolume);effects.values().forEach(c->setGain(c,masterVolume*effectsVolume));
    }
    private static void setGain(Clip clip,double volume) {
        if(clip==null || !clip.isControlSupported(FloatControl.Type.MASTER_GAIN))return;
        FloatControl gain=(FloatControl)clip.getControl(FloatControl.Type.MASTER_GAIN);
        float db=volume<=0?gain.getMinimum():(float)(20*Math.log10(volume));
        gain.setValue(Math.max(gain.getMinimum(),Math.min(gain.getMaximum(),db)));
    }

    void setSoundEffectsEnabled(boolean enabled) { soundEffectsEnabled = enabled; }

    void setMusicEnabled(boolean enabled) {
        musicEnabled = enabled;
        updateMusic();
    }

    void play(String effect) {
        Clip clip = effects.get(effect);
        if (!soundEffectsEnabled || clip == null) return;
        clip.stop();
        clip.setFramePosition(0);
        clip.start();
    }

    void close() {
        effects.values().forEach(clip -> { if (clip != null) clip.close(); });
        if (music != null) music.close();
    }

    private void updateMusic() {
        if (music == null) return;
        if (musicEnabled) {
            if (!music.isRunning()) {
                music.setFramePosition(0);
                music.loop(Clip.LOOP_CONTINUOUSLY);
            }
        } else {
            music.stop();
        }
    }

    private static Clip load(String resource) {
        URL url = GameAudio.class.getResource(resource);
        if (url == null) return null;
        Clip clip=null;
        try (var stream = AudioSystem.getAudioInputStream(url)) {
            clip = AudioSystem.getClip();
            clip.open(stream);
            return clip;
        } catch (Exception unavailable) {
            if(clip!=null)clip.close();
            return null;
        }
    }
}
