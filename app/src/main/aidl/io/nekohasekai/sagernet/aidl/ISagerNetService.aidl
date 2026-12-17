package io.nekohasekai.sagernet.aidl;

import io.nekohasekai.sagernet.aidl.ISagerNetServiceCallback;
import io.nekohasekai.sagernet.aidl.LiveStatsBatch;

interface ISagerNetService {
  int getState();
  String getProfileName();

  void registerCallback(in ISagerNetServiceCallback cb, int id);
  oneway void unregisterCallback(in ISagerNetServiceCallback cb);
  // Clears the live counters and stored traffic for profileIds; "" on success, error text otherwise.
  String resetTraffic(in long[] profileIds);

  // The running instance's URL test in ms, or -2 for a stored connect-only result.
  int urlTest();

  // Refreshes the running instance's remote rule-sets; blocks up to about 60 s. Returns {"updated":n,"error":"text"}.
  String updateRuleSets();

  // The live graphs' points after afterSerial of session (bg.LiveStatsRecorder); another session returns them all.
  LiveStatsBatch liveStats(long session, long afterSerial);

  // Outbound groups of the running instance (selector / url-test groups, e.g. a custom full config).
  // Returns {"groups":[{"tag","type","selectable","selected","is_expand","items":[{"tag","type",
  // "url_test_time","url_test_delay"}]}],"error":""}.
  String outboundGroups();

  // Selects outboundTag in a selector group of the running instance; "" or the error text.
  String selectOutbound(String groupTag, String outboundTag);

  // Starts a URL test of the group (or a plain outbound); "" or the error text.
  String urlTestGroup(String groupTag);

  // Clash API mode of the running instance: {"mode":"...","modes":[...],"error":""}.
  String clashModeState();

  // Sets the Clash API mode; "" or the error text.
  String setClashMode(String mode);

  // Bytes of one outbound tag since the previous read; direction is "uplink" or "downlink".
  long queryOutboundStats(String tag, String direction);
}
