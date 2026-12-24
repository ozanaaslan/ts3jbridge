#pragma once

// Single include point for the TeamSpeak 3 plugin SDK headers.

#include <cstdint>

#include "plugin_definitions.h"
#include "teamlog/logtypes.h"
#include "teamspeak/public_definitions.h"
#include "teamspeak/public_errors.h"
#include "teamspeak/public_errors_rare.h"
#include "teamspeak/public_rare_definitions.h"
#include "ts3_functions.h"

namespace ts3jbridge {

// Function table handed to the plugin by the client (ts3plugin_setFunctionPointers).
const TS3Functions& ts3();

}  // namespace ts3jbridge
