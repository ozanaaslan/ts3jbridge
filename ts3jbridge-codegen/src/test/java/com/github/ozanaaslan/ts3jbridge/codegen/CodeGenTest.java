package com.github.ozanaaslan.ts3jbridge.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CodeGenTest {

    private static final Path SDK = Path.of("../ts3client-pluginsdk-26");

    private static CodeGen.Model model() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(SDK.resolve("include")), "no TeamSpeak SDK, run CMake first");
        return CodeGen.load(SDK.resolve("include"), SDK.resolve("src/plugin.h"));
    }

    @Test
    void parsesParamsAndTypes() {
        var params = CHeader.parseParams("uint64 serverConnectionHandlerID, const char * message, char *** result, enum PluginMenuType type");
        assertEquals(List.of("uint64", "const char*", "char***", "enum PluginMenuType"), params.stream().map(CHeader.Param::type).toList());
        assertEquals("type", params.get(3).name());
    }

    @Test
    void enumValuesFollowReferences() {
        var enums = CHeader.parseEnums(Map.of("x.h", "enum A { A_ONE = 0x10, A_TWO, A_END };\nenum B { B_X = A_END, B_Y = (1 << 3) | 1 };"));
        assertEquals(18, enums.get(1).constants().get(0).value());
        assertEquals(9, enums.get(1).constants().get(1).value());
    }

    @Test
    void prefixStripping() {
        var e = new CHeader.CEnum("ConnectStatus", "h", List.of(new CHeader.EnumConstant("STATUS_DISCONNECTED", 0),
                new CHeader.EnumConstant("STATUS_CONNECTING", 1)));
        assertEquals(List.of("DISCONNECTED", "CONNECTING"), EnumGenerator.javaConstantNames(e));
    }

    @Test
    void coversTheWholeSdk() throws Exception {
        var model = model();
        // Everything in TS3Functions is generated except the documented skips.
        int table = CHeader.parseFunctionTable(CHeader.read(SDK.resolve("include/ts3_functions.h"))).size();
        assertEquals(table, model.functions().functions().size() + FunctionGenerator.SKIPPED.size());
        // Every ts3plugin_on* callback has an event.
        long onCallbacks = CHeader.parseExports(CHeader.read(SDK.resolve("src/plugin.h"))).stream().filter(f -> f.name().startsWith("on")).count();
        assertEquals(onCallbacks + 1, model.callbacks().callbacks().size());
        assertTrue(model.enums().size() > 40);
    }

    @Test
    void classifiesTrickyFunctions() throws Exception {
        var fns = model().functions().functions();
        var connectInfo = fns.stream().filter(f -> f.name().equals("getServerConnectInfo")).findFirst().orElseThrow();
        assertEquals(3, connectInfo.outputs().size());
        var addPerm = fns.stream().filter(f -> f.name().equals("requestChannelAddPerm")).findFirst().orElseThrow();
        assertTrue(addPerm.params().stream().filter(FunctionGenerator.P::sized).count() >= 2);
        var version = fns.stream().filter(f -> f.name().equals("getClientLibVersionNumber")).findFirst().orElseThrow();
        assertEquals("()J", FunctionGenerator.nativeSignature(version));
        var device = fns.stream().filter(f -> f.name().equals("getCurrentPlaybackDeviceName")).findFirst().orElseThrow();
        assertEquals("(J[[B[I)V", FunctionGenerator.nativeSignature(device));
    }
}
