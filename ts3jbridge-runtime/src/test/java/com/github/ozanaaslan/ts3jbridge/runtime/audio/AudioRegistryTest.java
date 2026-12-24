package com.github.ozanaaslan.ts3jbridge.runtime.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.audio.Audio;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioClip;
import com.github.ozanaaslan.ts3jbridge.api.audio.Effects;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.Custom3dRolloffCalculationClientEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.EditCapturedVoiceDataEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.EditPlaybackVoiceDataEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AudioRegistryTest {

    private final List<String> calls = new CopyOnWriteArrayList<>();
    private volatile int pushToTalkReleased;
    private final Ts3Functions sdk = (Ts3Functions) Proxy.newProxyInstance(Ts3Functions.class.getClassLoader(), new Class<?>[] {Ts3Functions.class}, (p, m, a) -> {
        calls.add(m.getName() + " " + Arrays.toString(a));
        if (m.getName().equals("setClientSelfVariableAsInt")) {
            pushToTalkReleased = (Integer) a[2];
        } else if (m.getName().equals("getClientSelfVariableAsInt")) {
            return pushToTalkReleased;
        }
        return m.getReturnType() == long.class ? (Object) 77L : m.getReturnType() == int.class ? (Object) 0 : null;
    });
    private final TeamSpeak ts = (TeamSpeak) Proxy.newProxyInstance(TeamSpeak.class.getClassLoader(), new Class<?>[] {TeamSpeak.class}, (p, m, a) -> sdk);
    private final Logger logger = RuntimeLog.inMemoryForTests().logger("t");
    private final EventBusImpl bus = new EventBusImpl();
    private final AudioRegistry registry = new AudioRegistry(ts, bus.view("ts3jbridge", logger));
    private final Audio audio = registry.forOwner("mod", bus.view("mod", logger), logger);
    private final Server server = Servers.of(sdk).get(1);

    private EditCapturedVoiceDataEvent mic(int value, boolean sent) {
        short[] s = new short[480];
        Arrays.fill(s, (short) value);
        return bus.post(new EditCapturedVoiceDataEvent(1, s, 480, 1, sent ? AudioRegistry.SEND : 0));
    }

    @Test
    void microphoneEffectMarksTheSoundAsEditedButDoesNotSendIt() {
        var sub = audio.microphone(Effects.volume(0.5));
        EditCapturedVoiceDataEvent quiet = mic(1000, false);
        assertEquals(500, quiet.samples()[3]);
        assertEquals(AudioRegistry.EDITED, quiet.edited());
        assertEquals(AudioRegistry.EDITED | AudioRegistry.SEND, mic(1000, true).edited());
        sub.unsubscribe();
        assertEquals(0, mic(1000, false).edited());
    }

    @Test
    void aSpokenClipNeverSendsAnUnsentMicrophone() throws Exception {
        short[] clip = new short[600 * 2];
        Arrays.fill(clip, (short) 100);
        audio.speak(server, new AudioClip(clip));

        EditCapturedVoiceDataEvent other = bus.post(new EditCapturedVoiceDataEvent(2, new short[480], 480, 1, 0));
        assertEquals(0, other.edited());

        EditCapturedVoiceDataEvent first = mic(5000, false);
        assertEquals(100, first.samples()[0]); // the clip alone, without the 5000 of the microphone
        assertEquals(AudioRegistry.EDITED | AudioRegistry.SEND, first.edited());

        EditCapturedVoiceDataEvent last = mic(5000, false);
        assertEquals(100, last.samples()[119]);
        assertEquals(0, last.samples()[120]); // clip over: silence, still not the microphone

        for (int i = 0; i < 200 && bus.handlerCount("mod") > 0; i++) {
            Thread.sleep(10);
        }
        assertEquals(0, bus.handlerCount("mod"));
        assertEquals(0, mic(5000, false).edited());
    }

    @Test
    void aClipIsMixedWithAVoiceThatIsSentAnyway() {
        audio.speak(server, new AudioClip(new short[] {100, 100, 100, 100}));
        assertEquals(5100, mic(5000, true).samples()[1]);
    }

    @Test
    void otherModulesDoNotGetTheVoiceEitherWhileTheMicrophoneIsOpenForASound() {
        pushToTalkReleased = 1;
        int[] heard = new int[1];
        audio.microphone(block -> heard[0] = block.samples()[0]);
        mic(5000, true);
        assertEquals(5000, heard[0]);
        audio.speak(server, new AudioClip(new short[9600]));
        mic(5000, true);
        assertEquals(0, heard[0]);
    }

    @Test
    void pushToTalkIsOpenedForTheSoundsOnlyAndNeverSendsTheVoice() throws Exception {
        pushToTalkReleased = 1;
        short[] hundred = new short[4800];
        Arrays.fill(hundred, (short) 100);
        var first = audio.speak(server, new AudioClip(hundred));
        var second = audio.speak(server, new AudioClip(hundred));
        assertEquals(0, pushToTalkReleased);
        assertEquals(200, mic(5000, true).samples()[1]); // TeamSpeak sends now: both sounds, no voice
        first.setPaused(true);
        assertEquals(100, mic(5000, true).samples()[1]);
        first.stop();
        assertEquals(0, pushToTalkReleased); // the second one still needs it
        assertTrue(second.isPlaying());
        second.stop();
        assertEquals(1, pushToTalkReleased);
        assertEquals(0, mic(5000, true).samples()[1]); // recorded before TeamSpeak has closed it
        Thread.sleep(700);
        assertEquals(0, bus.handlerCount("mod"));
        assertEquals(1, pushToTalkReleased);
    }

    @Test
    void theVoiceStaysOutWhenAModuleStopsWhileItsSoundHoldsTheMicrophoneOpen() throws Exception {
        pushToTalkReleased = 1;
        audio.speak(server, new AudioClip(new short[96_000]));
        assertEquals(0, mic(5000, true).samples()[1]);
        bus.removeOwner("mod"); // in the order of the module manager
        assertEquals(0, mic(5000, true).samples()[1]);
        registry.removeOwner("mod");
        assertEquals(1, pushToTalkReleased);
        assertEquals(0, mic(5000, true).samples()[1]); // recorded before TeamSpeak has closed it
        Thread.sleep(700);
        assertEquals(5000, mic(5000, true).samples()[1]); // the user presses the key
    }

    @Test
    void aClipOnlyIHearIsPlayedByTeamSpeakItself() throws Exception {
        short[] half = new short[24_000 * 2];
        Arrays.fill(half, (short) 1000);
        var sound = audio.play(server, new AudioClip(half).volume(0.5));
        String call = calls.stream().filter(c -> c.startsWith("playWaveFileHandle [1, ")).findFirst().orElseThrow();
        Path file = Path.of(call.substring("playWaveFileHandle [1, ".length(), call.length() - ", 0]".length()));
        AudioClip written = AudioClip.load(file);
        assertEquals(24_000, written.frames());
        assertEquals(500, written.sample(100, 1, 2));
        sound.setPaused(true);
        Thread.sleep(1200);
        assertTrue(sound.isPlaying()); // paused: not over yet
        sound.setPaused(false);
        for (int i = 0; i < 300 && (sound.isPlaying() || Files.exists(file)); i++) {
            Thread.sleep(10);
        }
        assertEquals(false, sound.isPlaying());
        assertEquals(false, Files.exists(file));
        assertEquals(1, calls.stream().filter("closeWaveFileHandle [1, 77]"::equals).count());
    }

    @Test
    void aCutClipKeepsOnlyThatPart() {
        short[] ramp = new short[48_000 * 2];
        for (int i = 0; i < ramp.length; i++) {
            ramp[i] = (short) (i / 2 / 48);
        }
        AudioClip part = new AudioClip(ramp).cut(0.25, 0.5).cut(0.05, 9);
        assertEquals(0.2, part.seconds(), 1e-9);
        assertEquals(300, part.sample(0, 0, 2));
        assertEquals(499, part.sample(part.frames() - 1, 1, 2));
    }

    @Test
    void voicesHaveTheirOwnMemoryAndOneClientCanBeChosen() {
        audio.voices(() -> Effects.echo(0.01, 0.5));
        short[] loud = new short[480];
        Arrays.fill(loud, (short) 1000);
        bus.post(new EditPlaybackVoiceDataEvent(1, 7, loud, 480, 1));
        short[] silentOther = new short[480];
        bus.post(new EditPlaybackVoiceDataEvent(1, 8, silentOther, 480, 1));
        assertArrayEquals(new short[480], silentOther);
        short[] tail = new short[480];
        bus.post(new EditPlaybackVoiceDataEvent(1, 7, tail, 480, 1));
        assertEquals(500, tail[0]);
    }

    @Test
    void everythingIsPutBackWhenTheModuleStops(@TempDir Path dir) throws Exception {
        Path wav = Files.createFile(dir.resolve("a.wav"));
        audio.play(server, wav, true).at(1, 0, 0);
        audio.space(server).circle(List.of(server.client(7), server.client(8)), 2);
        audio.space(server).look(1, 0);
        audio.space(server).volumeByDistance(d -> 1 - d / 10);
        assertEquals(0.5f, bus.post(new Custom3dRolloffCalculationClientEvent(1, 7, 5, 1)).volume(), 0.001f);
        assertTrue(calls.contains("channelset3DAttributes [1, 7, Vector3[x=0.0, y=0.0, z=2.0]]"), calls.toString());
        calls.clear();
        bus.removeOwner("mod");
        registry.removeOwner("mod");
        assertTrue(calls.contains("closeWaveFileHandle [1, 77]"), calls.toString());
        assertTrue(calls.contains("channelset3DAttributes [1, 8, Vector3[x=0.0, y=0.0, z=0.0]]"), calls.toString());
        assertTrue(calls.stream().anyMatch(c -> c.startsWith("systemset3DListenerAttributes [1")), calls.toString());
    }
}
