package io.nekohasekai.sagernet.aidl;

import io.nekohasekai.sagernet.aidl.ISagerNetServiceCallback;
import io.nekohasekai.sagernet.aidl.LiveStatsBatch;

interface ISagerNetService {
  int getState();
  String getProfileName();

  void registerCallback(in ISagerNetServiceCallback cb, int id);
  oneway void unregisterCallback(in ISagerNetServiceCallback cb);
  oneway void resetTraffic(in long[] profileIds);

  // The running instance's URL test in ms, or -2 for a stored connect-only result.
  int urlTest();

  // Refreshes the running instance's remote rule-sets; blocks up to about 60 s. Returns {"updated":n,"error":"text"}.
  String updateRuleSets();

  // The live graphs' points after afterSerial of session (bg.LiveStatsRecorder); another session returns them all.
  LiveStatsBatch liveStats(long session, long afterSerial);
}
