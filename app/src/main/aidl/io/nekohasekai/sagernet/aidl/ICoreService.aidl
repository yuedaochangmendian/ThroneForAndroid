package io.nekohasekai.sagernet.aidl;

import io.nekohasekai.sagernet.aidl.IChainStepCallback;
import io.nekohasekai.sagernet.aidl.ISubscriptionCallback;
import io.nekohasekai.sagernet.aidl.ITestSessionCallback;
import io.nekohasekai.sagernet.bg.test.TestSpec;

interface ICoreService {
  // Test sessions: returns the session id, -1 while another session runs; stopTests stops the running one.
  int startTest(in TestSpec spec, ITestSessionCallback cb);
  void stopTests();
  int runningTestSession();

  // Chain editor hop test: URL-tests the unsaved hops (top first) of a chain in group gid, storing nothing; false while
  // a test session runs, else cb gets one onDone. stopChainStepTest stops it and leaves a session alone.
  boolean startChainStepTest(in long[] hops, long gid, IChainStepCallback cb);
  void stopChainStepTest();

  // Subscriptions (desktop GroupUpdater queue).
  void refreshGroup(long gid, boolean showDiff);
  void refreshAll(boolean onlyAllowed);
  long subscribeUrl(String url, String name, boolean autoUpdate);
  void importUrl(String url, long gid);
  // One import of every file in paths; fileNames[i]: base name of the user's file paths[i] came from, "" for other text.
  void importFiles(in String[] paths, long gid, in String[] fileNames);
  String groupAction(long gid, String action);
  void registerSubscriptionCallback(ISubscriptionCallback cb);
  void unregisterSubscriptionCallback(ISubscriptionCallback cb);

  // Performance profile of :bg: blocks for the window (at most 60 s) or until stopDiagnostics, attaches each file of
  // attachmentPaths by its name and writes the zip to outputPath; returns "" or the error (see CoreDiagnostics).
  String captureDiagnostics(int durationMs, boolean contention, boolean trace, in String[] attachmentPaths, String outputPath);
  void stopDiagnostics();

  // Rule tester: walks the running instance's route rules, or a routing profile's config started stripped; blocks up
  // to 30 s plus the build. Request and reply are JSON (see RouteTester).
  String testRoute(String requestJson);

  // Service check: the categories and checks of the definitions a check would run with, downloading a newer copy when
  // due; returns the ParseServiceChecks description JSON, "" when the core cannot describe them (see ServiceDefinitions).
  String describeServiceChecks();

}
