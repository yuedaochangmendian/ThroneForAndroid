package mobile

import (
	"context"
	"errors"
	"time"

	"ThroneCore/internal/probe"
	"ThroneCore/internal/testenv"

	box "github.com/sagernet/sing-box"
	"github.com/sagernet/sing-box/adapter"
	E "github.com/sagernet/sing/common/exceptions"
)

const testReportInterval = 200 * time.Millisecond

var errInstanceNotRunning = E.New("instance is not running")

// One request shape for every probe kind: the speed-test fields are ignored by the URL and IP tests.
// The tag and full-config lists stay unexported because gomobile binds no slice but []byte.
type TestRequest struct {
	CoreConfig         string
	URL                string
	MaxConcurrency     int32
	TimeoutMs          int32
	UseDefaultOutbound bool
	TestCurrent        bool

	// IP test: an exit_lookup_provider id; "" or "auto" tries several.
	IPProvider string

	// Service test: the definitions document, "" = the embedded default.
	ServiceChecks string
	SkipIPInfo    bool

	tags        []string
	serviceOnly []string
}

func (r *TestRequest) AddOutboundTag(tag string) {
	r.tags = append(r.tags, tag)
}

type URLTestHandler interface {
	// inconclusive: the default interface was gone or replaced while this test ran, so err says nothing about the server
	// (the desktop's URLTestResp.inconclusive). Never set for a pass or an aborted test.
	OnResult(tag string, latencyMs int32, err string, inconclusive bool)
	OnDone()
}

type IPTestHandler interface {
	OnResult(tag string, ip string, countryCode string, err string)
	OnDone()
}

// The probe box gets no PlatformLogWriter: it shares no cache.db and keeps no accounting.
func prepareTestEnv(current *Instance, testCurrent bool, platform PlatformInterface, request *TestRequest) (*testenv.Env[*boxHandle], error) {
	if testCurrent {
		if current == nil || !current.running() {
			return nil, errInstanceNotRunning
		}
		return testenv.Current(current.handle, request.tags, request.UseDefaultOutbound), nil
	}

	envRequest := testenv.Request{
		Tags:               request.tags,
		UseDefaultOutbound: request.UseDefaultOutbound,
	}
	return testenv.Prepare(envRequest, nil, func(publish func(context.Context)) (*boxHandle, func(), error) {
		var platformInterface adapter.PlatformInterface
		if platform != nil {
			platformInterface = newPlatformInterfaceWrapper(platform)
		}
		ctx := newBoxContext(platform, platformInterface)
		options, err := parseConfig(ctx, request.CoreConfig)
		if err != nil {
			return nil, nil, err
		}
		probe.LimitWireGuardWorkers(&options)
		ctx, cancel := context.WithCancel(ctx)
		boxInstance, err := box.New(box.Options{
			Context: ctx,
			Options: options,
		})
		if err != nil {
			cancel()
			return nil, nil, E.Cause(err, "create service")
		}
		// Before Start, which flushes the lines logged so far; a disabled log is a no-op factory.
		logFactory := boxInstance.LogFactory()
		logFactory.AttachPlatformWriter(testLogWriter{level: logFactory.Level()})
		publish(ctx)
		closeBox := func() { closeBoxWithTimeout(cancel, boxInstance, boxCloseTimeout, false) }
		if err = boxInstance.Start(); err != nil {
			closeBox()
			return nil, nil, E.Cause(err, "start service")
		}
		return &boxHandle{ctx: ctx, Box: boxInstance}, closeBox, nil
	})
}

func errorString(err error) string {
	if err == nil {
		return ""
	}
	return err.Error()
}

// Results reach the handler as they land, the way the desktop polls QueryURLTest / QueryIPTest / QueryCountryTest,
// by draining the probe's result buffer while the batch runs; the batch's return value then fills in whatever the
// drain missed (aborted tags are never published to the buffer).
type testReporter[T any] struct {
	source   func() []*T
	tagOf    func(*T) string
	emit     func(*T)
	tags     map[string]struct{}
	reported map[string]struct{}
}

func newTestReporter[T any](tags []string, source func() []*T, tagOf func(*T) string, emit func(*T)) *testReporter[T] {
	reporter := &testReporter[T]{
		source:   source,
		tagOf:    tagOf,
		emit:     emit,
		tags:     make(map[string]struct{}, len(tags)),
		reported: make(map[string]struct{}, len(tags)),
	}
	for _, tag := range tags {
		reporter.tags[tag] = struct{}{}
	}
	return reporter
}

func (r *testReporter[T]) report(result *T) {
	if result == nil {
		return
	}
	tag := r.tagOf(result)
	if _, ours := r.tags[tag]; !ours {
		return
	}
	if _, done := r.reported[tag]; done {
		return
	}
	r.reported[tag] = struct{}{}
	r.emit(result)
}

func (r *testReporter[T]) drain() {
	for _, result := range r.source() {
		r.report(result)
	}
}

func (r *testReporter[T]) run(batch func() []*T) {
	stop := make(chan struct{})
	stopped := make(chan struct{})
	go func() {
		defer close(stopped)
		ticker := time.NewTicker(testReportInterval)
		defer ticker.Stop()
		for {
			select {
			case <-stop:
				return
			case <-ticker.C:
				r.drain()
			}
		}
	}()
	results := batch()
	close(stop)
	<-stopped
	r.drain()
	for _, result := range results {
		r.report(result)
	}
}

func inconclusiveFailure(result *probe.URLTestResult, outage *probe.Outage) bool {
	if result.Error == nil || errors.Is(result.Error, probe.ErrTestAborted) || errors.Is(result.Error, context.Canceled) {
		return false
	}
	return outage.Overlaps(result.Started, result.Finished)
}

// current is only consulted when request.TestCurrent is set; platform wires protect, the interface
// monitor and the local DNS transport into the probe box and may be nil off-device.
func StartURLTest(current *Instance, platform PlatformInterface, request *TestRequest, handler URLTestHandler) error {
	if request == nil || handler == nil {
		return E.New("nil request or handler")
	}
	env, err := prepareTestEnv(current, request.TestCurrent, platform, request)
	if err != nil {
		return err
	}
	// Held, not re-read: StopTests rearms a fresh context.
	testCtx := probe.TestContext()
	if request.TestCurrent {
		testCtx = probe.LiveInstance(testCtx)
	}
	// A muxed config needs a warm connection; the live instance already is one.
	twice := !request.TestCurrent
	timeout := time.Duration(request.TimeoutMs) * time.Millisecond
	// A probe box's monitor follows the same default network as the running box's, and is the only one when none runs.
	outage, stopWatch := probe.WatchOutage(env.Box.Network().InterfaceMonitor())
	go func() {
		defer handler.OnDone()
		defer env.Close()
		defer stopWatch()
		newTestReporter(env.Tags, probe.URLReporter.Results,
			func(result *probe.URLTestResult) string { return result.Tag },
			func(result *probe.URLTestResult) {
				handler.OnResult(result.Tag, int32(result.Duration.Milliseconds()), errorString(result.Error),
					inconclusiveFailure(result, outage))
			},
		).run(func() []*probe.URLTestResult {
			return probe.BatchURLTest(testCtx, env.Box, env.Tags, request.URL, int(request.MaxConcurrency), twice, timeout)
		})
	}()
	return nil
}

// Always builds its own box: there is no test-current variant of an IP test.
func StartIPTest(platform PlatformInterface, request *TestRequest, handler IPTestHandler) error {
	if request == nil || handler == nil {
		return E.New("nil request or handler")
	}
	env, err := prepareTestEnv(nil, false, platform, request)
	if err != nil {
		return err
	}
	testCtx := probe.TestContext()
	timeout := time.Duration(request.TimeoutMs) * time.Millisecond
	go func() {
		defer handler.OnDone()
		defer env.Close()
		newTestReporter(env.Tags, probe.IPReporter.Results,
			func(result *probe.IPTestResult) string { return result.Tag },
			func(result *probe.IPTestResult) {
				handler.OnResult(result.Tag, result.Result.IP, result.Result.CountryCode, errorString(result.Error))
			},
		).run(func() []*probe.IPTestResult {
			return probe.BatchIPTest(testCtx, env.Box, env.Tags, int(request.MaxConcurrency), true, timeout, request.IPProvider)
		})
	}()
	return nil
}

func StopTests() {
	probe.CancelTests()
}
