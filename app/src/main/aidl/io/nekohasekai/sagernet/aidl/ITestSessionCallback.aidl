package io.nekohasekai.sagernet.aidl;

// Streams one test session of ICoreService.startTest. Latency codes follow the desktop: >0 ms, -1 failed,
// -2 connected but the probe failed, -3 failed while the local network was down or changed, 0 aborted (untested).
// A service check's result is stored in profiles.service_checks; only its error
// ("" = checked) comes here. A compound session announces each step with onStep, the step's kind and the profiles
// it tests, before the step's onStarted.
oneway interface ITestSessionCallback {
  void onStarted(int session, int kind, int total);
  void onUrlResult(long profileId, int latency, String error);
  void onIpResult(long profileId, String ip, String country, String error);
  void onServiceResult(long profileId, String error);
  void onDone(int session, boolean cancelled);
  void onStep(int session, int kind, in long[] profileIds);
}
