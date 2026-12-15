package mobile

import (
	"context"
	"errors"
	"io"
	stdlog "log"
	"slices"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"ThroneCore/internal/probe"

	box "github.com/sagernet/sing-box"
	"github.com/sagernet/sing-box/adapter"
	"github.com/sagernet/sing-box/common/trafficcontrol"
	"github.com/sagernet/sing-box/common/urltest"
	C "github.com/sagernet/sing-box/constant"
	"github.com/sagernet/sing-box/experimental/clashmode"
	"github.com/sagernet/sing-box/log"
	"github.com/sagernet/sing-box/option"
	tun "github.com/sagernet/sing-tun"
	"github.com/sagernet/sing/common/control"
	E "github.com/sagernet/sing/common/exceptions"
	F "github.com/sagernet/sing/common/format"
	"github.com/sagernet/sing/common/x/list"
	"github.com/sagernet/sing/service"
	"github.com/sagernet/sing/service/pause"
)

const boxCloseTimeout = 2 * time.Second

// Main boxes past Start and not yet closed; probe boxes are not Instances.
var runningInstances atomic.Int32

// The last Instance started and not yet closed.
var activeInstance atomic.Pointer[Instance]

type StartOptions struct {
	CoreConfig string
}

var _ probe.Box = (*boxHandle)(nil)

// The ctx handed to box.New is the box's service context (box.Context registers into the caller's
// registry and New reuses it), so no Box.Context() accessor is needed.
type boxHandle struct {
	ctx context.Context
	*box.Box
}

func (h *boxHandle) Context() context.Context {
	return h.ctx
}

type Instance struct {
	platform PlatformInterface
	wrapper  *platformInterfaceWrapper
	handle   *boxHandle
	cancel   context.CancelFunc

	pauseManager   pause.Manager
	outbounds      adapter.OutboundManager
	connections    adapter.ConnectionManager
	traffic        *trafficcontrol.Manager
	trafficCounter *outboundTrafficCounter
	clashMode      *clashmode.Manager
	cacheFile      adapter.CacheFile
	urlTestHistory *urltest.HistoryStorage
	logFactory     log.Factory
	// The route rules the router was built from, in its order, for TestRoute.
	routeRules []option.Rule

	interfaceMonitor  tun.DefaultInterfaceMonitor
	interfaceCallback *list.Element[tun.DefaultInterfaceUpdateCallback]
	interfaceAccess   sync.Mutex
	interfaceName     string
	interfaceIndex    int

	wokeAt          atomic.Int64
	resetAccess     sync.Mutex
	resetAt         int64
	resetNetworkKey string

	stateAccess     sync.Mutex
	started         bool
	closed          bool
	counted         bool
	localDNSFailure *LocalDNSFailure

	statusAccess      sync.Mutex
	statusSampled     bool
	lastUplinkTotal   int64
	lastDownlinkTotal int64

	outboundTrafficAccess sync.Mutex
	outboundTraffic       map[string]pendingTraffic
}

// Mirrors rpc.Start + boxmain.Create: the box over a context this package builds.
func NewInstance(platform PlatformInterface, options *StartOptions) (*Instance, error) {
	if platform == nil {
		return nil, E.New("nil platform interface")
	}
	if options == nil {
		return nil, E.New("nil start options")
	}
	if sDebug {
		stdlog.Println("Start:", options.CoreConfig)
	}
	wrapper := newPlatformInterfaceWrapper(platform)
	ctx := newBoxContext(platform, wrapper)
	boxOptions, err := parseConfig(ctx, options.CoreConfig)
	if err != nil {
		return nil, err
	}
	ctx, cancel := context.WithCancel(ctx)
	urlTestHistory := urltest.NewHistoryStorage()
	ctx = service.ContextWithPtr(ctx, urlTestHistory)
	boxInstance, err := box.New(box.Options{
		Context:           ctx,
		Options:           boxOptions,
		PlatformLogWriter: newPlatformLogWriter(boxOptions.Log),
	})
	if err != nil {
		cancel()
		urlTestHistory.Close()
		return nil, E.Cause(err, "create service")
	}
	var routeRules []option.Rule
	if boxOptions.Route != nil {
		routeRules = boxOptions.Route.Rules
	}
	instance := &Instance{
		platform:       platform,
		wrapper:        wrapper,
		handle:         &boxHandle{ctx: ctx, Box: boxInstance},
		cancel:         cancel,
		pauseManager:   service.FromContext[pause.Manager](ctx),
		outbounds:      service.FromContext[adapter.OutboundManager](ctx),
		connections:    service.FromContext[adapter.ConnectionManager](ctx),
		traffic:        service.PtrFromContext[trafficcontrol.Manager](ctx),
		clashMode:      service.PtrFromContext[clashmode.Manager](ctx),
		cacheFile:      service.FromContext[adapter.CacheFile](ctx),
		urlTestHistory: urlTestHistory,
		logFactory:     boxInstance.LogFactory(),
		routeRules:     routeRules,
	}
	instance.watchDefaultInterface(boxInstance.Network().InterfaceMonitor())
	if instance.traffic != nil {
		instance.trafficCounter = newOutboundTrafficCounter()
		instance.traffic.SetConnectionObserver(instance.trafficCounter)
	}
	return instance, nil
}

// Registered before Start, so the interface the box starts on is recorded rather than taken for a switch.
func (i *Instance) watchDefaultInterface(monitor tun.DefaultInterfaceMonitor) {
	if monitor == nil {
		return
	}
	if current := monitor.DefaultInterface(); current != nil {
		i.interfaceName, i.interfaceIndex = current.Name, current.Index
	}
	i.interfaceMonitor = monitor
	i.interfaceCallback = monitor.RegisterCallback(i.defaultInterfaceUpdated)
}

// sing-box resets its own connections on every update.
func (i *Instance) defaultInterfaceUpdated(defaultInterface *control.Interface, _ int) {
	if defaultInterface == nil {
		return
	}
	i.interfaceAccess.Lock()
	i.interfaceName, i.interfaceIndex = defaultInterface.Name, defaultInterface.Index
	i.interfaceAccess.Unlock()
}

func (i *Instance) Start() error {
	i.stateAccess.Lock()
	if i.closed {
		i.stateAccess.Unlock()
		return E.New("instance closed")
	}
	if i.started {
		i.stateAccess.Unlock()
		return E.New("instance already started")
	}
	i.started = true
	i.stateAccess.Unlock()
	if err := i.handle.Start(); err != nil {
		var dnsErr *localDNSError
		if errors.As(err, &dnsErr) {
			i.stateAccess.Lock()
			i.localDNSFailure = &LocalDNSFailure{Servers: dnsErr.servers}
			i.stateAccess.Unlock()
		}
		_ = i.Close()
		return E.Cause(err, "start service")
	}
	i.stateAccess.Lock()
	if !i.closed {
		i.counted = true
		runningInstances.Add(1)
		activeInstance.Store(i)
	}
	i.stateAccess.Unlock()
	i.resetAccess.Lock()
	i.resetNetworkKey = defaultNetworkKey(i.handle.Network())
	i.resetAccess.Unlock()
	return nil
}

// LocalDNSFailure describes a start that failed because the local DNS server got no answer.
type LocalDNSFailure struct {
	// Servers lists the default network's DNS servers that were asked, empty when Android's resolver was.
	Servers string
}

// LocalDNSFailure is non-nil once Start has failed on the local DNS server.
func (i *Instance) LocalDNSFailure() *LocalDNSFailure {
	i.stateAccess.Lock()
	defer i.stateAccess.Unlock()
	return i.localDNSFailure
}

func (i *Instance) Close() error {
	i.stateAccess.Lock()
	if i.closed {
		i.stateAccess.Unlock()
		return nil
	}
	i.closed = true
	if i.counted {
		i.counted = false
		runningInstances.Add(-1)
	}
	activeInstance.CompareAndSwap(i, nil)
	i.stateAccess.Unlock()
	if i.interfaceCallback != nil {
		i.interfaceMonitor.UnregisterCallback(i.interfaceCallback)
	}
	err := closeBoxWithTimeout(i.cancel, i.handle.Box, boxCloseTimeout, true)
	i.urlTestHistory.Close()
	return err
}

func (i *Instance) running() bool {
	i.stateAccess.Lock()
	defer i.stateAccess.Unlock()
	return i.started && !i.closed
}

func (i *Instance) Pause() {
	if i.running() && i.pauseManager != nil {
		i.pauseManager.DevicePause()
	}
}

func (i *Instance) Wake() {
	if !i.running() {
		return
	}
	i.wokeAt.Store(time.Now().UnixNano())
	if i.pauseManager != nil {
		i.pauseManager.DeviceWake()
	}
}

func (i *Instance) NeedWIFIState() bool {
	if !i.running() {
		return false
	}
	return i.handle.Network().NeedWIFIState()
}

func (i *Instance) UpdateWIFIState() {
	if i.running() {
		i.handle.Network().UpdateWIFIState(i.handle.ctx)
	}
}

// The app resets right after a wake and after a default-network report; a reset this soon after one is that one.
const automaticResetWindow = 10 * time.Second

// An automatic reset on the default network the last reset found still closes every connection, but leaves WireGuard
// its flow: rebinding it would make a WireGuard peer behind a slow detour start its handshake over after every wake.
// Any other reset, the user's included, is a full one.
func (i *Instance) ResetNetwork() {
	if !i.running() {
		return
	}
	network := i.handle.Network()
	key := defaultNetworkKey(network)
	trigger := max(i.wokeAt.Load(), i.wrapper.reportedAt.Load())
	now := time.Now().UnixNano()
	i.resetAccess.Lock()
	automatic := trigger > i.resetAt && time.Duration(now-trigger) < automaticResetWindow
	sameNetwork := automatic && key != "" && key == i.resetNetworkKey
	i.resetAt = now
	i.resetNetworkKey = key
	i.resetAccess.Unlock()
	if sameNetwork {
		i.resetConnections()
		return
	}
	network.ResetNetwork(i.handle.ctx)
}

// NetworkManager.ResetNetwork without the WireGuard rebind.
func (i *Instance) resetConnections() {
	ctx := i.handle.ctx
	if i.connections != nil {
		i.connections.CloseAll()
	}
	var listeners []adapter.InterfaceUpdateListener
	for _, endpoint := range i.handle.Endpoint().Endpoints() {
		if listener, isListener := endpoint.(adapter.InterfaceUpdateListener); isListener && endpoint.Type() != C.TypeWireGuard {
			listeners = append(listeners, listener)
		}
	}
	for _, inbound := range i.handle.Inbound().Inbounds() {
		if listener, isListener := inbound.(adapter.InterfaceUpdateListener); isListener {
			listeners = append(listeners, listener)
		}
	}
	for _, outbound := range i.handle.Outbound().Outbounds() {
		if listener, isListener := outbound.(adapter.InterfaceUpdateListener); isListener {
			listeners = append(listeners, listener)
		}
	}
	for _, listener := range listeners {
		listener.InterfaceUpdated(ctx)
	}
	i.handle.Router().ResetNetwork()
}

// The default interface's name, index and addresses as the app last reported them; empty when there is none.
func defaultNetworkKey(network adapter.NetworkManager) string {
	if network.InterfaceMonitor() == nil {
		return ""
	}
	defaultInterface := network.DefaultNetworkInterface()
	if defaultInterface == nil {
		return ""
	}
	addresses := make([]string, 0, len(defaultInterface.Addresses))
	for _, address := range defaultInterface.Addresses {
		addresses = append(addresses, address.String())
	}
	slices.Sort(addresses)
	return F.ToString(defaultInterface.Name, "/", defaultInterface.Index, "/", strings.Join(addresses, ","))
}

// boxmain.Box.CloseWithTimeout's semantics: cancel and Close on a goroutine, warn once the timer fires,
// and only a blocking caller learns the close error.
func closeBoxWithTimeout(cancel context.CancelFunc, closer io.Closer, timeout time.Duration, block bool) error {
	start := time.Now()
	timer := time.NewTimer(timeout)
	defer timer.Stop()
	done := make(chan struct{})
	var closeErr error
	go func() {
		cancel()
		closeErr = closer.Close()
		close(done)
	}()
	select {
	case <-done:
	case <-timer.C:
		stdlog.Println("[Warning] sing-box close takes longer than expected")
		if !block {
			return nil
		}
		<-done
	}
	stdlog.Printf("[Info] sing-box closed in %d ms", time.Since(start).Milliseconds())
	return closeErr
}
