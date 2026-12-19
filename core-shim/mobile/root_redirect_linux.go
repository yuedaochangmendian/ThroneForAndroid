//go:build linux || android

package mobile

import (
	"bufio"
	"context"
	"encoding/binary"
	"fmt"
	"io"
	"net"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/sagernet/sing-box/adapter"
	"github.com/sagernet/sing-box/common/srs"
	tun "github.com/sagernet/sing-tun"
	"github.com/sagernet/sing/common"
	"github.com/sagernet/sing/common/control"
	E "github.com/sagernet/sing/common/exceptions"
	F "github.com/sagernet/sing/common/format"
	"github.com/sagernet/sing/common/json"
	"github.com/sagernet/sing/common/logger"
	M "github.com/sagernet/sing/common/metadata"
	N "github.com/sagernet/sing/common/network"
	"github.com/sagernet/sing/common/ranges"
	"golang.org/x/sys/unix"
)

// ------------------------------------------------------------------------------------------------ options codec

type rootAutoRedirectOptions struct {
	InterfaceName            string                 `json:"interface_name"`
	Inet4Address             []netip.Prefix         `json:"inet4_address,omitempty"`
	Inet6Address             []netip.Prefix         `json:"inet6_address,omitempty"`
	MTU                      uint32                 `json:"mtu,omitempty"`
	DNSMode                  string                 `json:"dns_mode,omitempty"`
	DNSAddress               []netip.Addr           `json:"dns_address,omitempty"`
	IPRoute2TableIndex       int                    `json:"iproute2_table_index,omitempty"`
	IPRoute2RuleIndex        int                    `json:"iproute2_rule_index,omitempty"`
	AutoRedirectInputMark    uint32                 `json:"auto_redirect_input_mark,omitempty"`
	AutoRedirectOutputMark   uint32                 `json:"auto_redirect_output_mark,omitempty"`
	AutoRedirectResetMark    uint32                 `json:"auto_redirect_reset_mark,omitempty"`
	AutoRedirectNFQueue      uint16                 `json:"auto_redirect_nfqueue,omitempty"`
	ExcludeMPTCP             bool                   `json:"exclude_mptcp,omitempty"`
	Inet4LoopbackAddress     []netip.Addr           `json:"inet4_loopback_address,omitempty"`
	Inet6LoopbackAddress     []netip.Addr           `json:"inet6_loopback_address,omitempty"`
	StrictRoute              bool                   `json:"strict_route,omitempty"`
	Inet4RouteAddress        []netip.Prefix         `json:"inet4_route_address,omitempty"`
	Inet6RouteAddress        []netip.Prefix         `json:"inet6_route_address,omitempty"`
	Inet4RouteExcludeAddress []netip.Prefix         `json:"inet4_route_exclude_address,omitempty"`
	Inet6RouteExcludeAddress []netip.Prefix         `json:"inet6_route_exclude_address,omitempty"`
	IncludeInterface         []string               `json:"include_interface,omitempty"`
	ExcludeInterface         []string               `json:"exclude_interface,omitempty"`
	BridgeInterface          []string               `json:"bridge_interface,omitempty"`
	IncludeUID               []ranges.Range[uint32] `json:"include_uid,omitempty"`
	ExcludeUID               []ranges.Range[uint32] `json:"exclude_uid,omitempty"`
	IncludeMACAddress        []net.HardwareAddr     `json:"include_mac_address,omitempty"`
	ExcludeMACAddress        []net.HardwareAddr     `json:"exclude_mac_address,omitempty"`
	TableName                string                 `json:"table_name"`
	RedirectPort             uint16                 `json:"redirect_port"`
}

func encodeAutoRedirectOptions(options adapter.AutoRedirectOptions) ([]byte, error) {
	tunOptions := options.TunOptions
	content, err := json.Marshal(rootAutoRedirectOptions{
		InterfaceName:            tunOptions.Name,
		Inet4Address:             tunOptions.Inet4Address,
		Inet6Address:             tunOptions.Inet6Address,
		MTU:                      tunOptions.MTU,
		DNSMode:                  tunOptions.DNSModeOrDefault(),
		DNSAddress:               tunOptions.DNSAddress,
		IPRoute2TableIndex:       tunOptions.IPRoute2TableIndex,
		IPRoute2RuleIndex:        tunOptions.IPRoute2RuleIndex,
		AutoRedirectInputMark:    tunOptions.AutoRedirectInputMark,
		AutoRedirectOutputMark:   tunOptions.AutoRedirectOutputMark,
		AutoRedirectResetMark:    tunOptions.AutoRedirectResetMark,
		AutoRedirectNFQueue:      tunOptions.AutoRedirectNFQueue,
		ExcludeMPTCP:             tunOptions.ExcludeMPTCP,
		Inet4LoopbackAddress:     tunOptions.Inet4LoopbackAddress,
		Inet6LoopbackAddress:     tunOptions.Inet6LoopbackAddress,
		StrictRoute:              tunOptions.StrictRoute,
		Inet4RouteAddress:        tunOptions.Inet4RouteAddress,
		Inet6RouteAddress:        tunOptions.Inet6RouteAddress,
		Inet4RouteExcludeAddress: tunOptions.Inet4RouteExcludeAddress,
		Inet6RouteExcludeAddress: tunOptions.Inet6RouteExcludeAddress,
		IncludeInterface:         tunOptions.IncludeInterface,
		ExcludeInterface:         tunOptions.ExcludeInterface,
		BridgeInterface:          tunOptions.BridgeInterface,
		IncludeUID:               tunOptions.IncludeUID,
		ExcludeUID:               tunOptions.ExcludeUID,
		IncludeMACAddress:        tunOptions.IncludeMACAddress,
		ExcludeMACAddress:        tunOptions.ExcludeMACAddress,
		TableName:                options.TableName,
		RedirectPort:             options.RedirectPort,
	})
	if err != nil {
		return nil, E.Cause(err, "encode auto-redirect options")
	}
	return content, nil
}

func decodeAutoRedirectOptions(content []byte) (*tun.Options, string, uint16, error) {
	var options rootAutoRedirectOptions
	err := json.Unmarshal(content, &options)
	if err != nil {
		return nil, "", 0, E.Cause(err, "decode auto-redirect options")
	}
	return &tun.Options{
		Name:                     options.InterfaceName,
		Inet4Address:             options.Inet4Address,
		Inet6Address:             options.Inet6Address,
		MTU:                      options.MTU,
		DNSMode:                  options.DNSMode,
		DNSAddress:               options.DNSAddress,
		IPRoute2TableIndex:       options.IPRoute2TableIndex,
		IPRoute2RuleIndex:        options.IPRoute2RuleIndex,
		AutoRedirectInputMark:    options.AutoRedirectInputMark,
		AutoRedirectOutputMark:   options.AutoRedirectOutputMark,
		AutoRedirectResetMark:    options.AutoRedirectResetMark,
		AutoRedirectNFQueue:      options.AutoRedirectNFQueue,
		ExcludeMPTCP:             options.ExcludeMPTCP,
		Inet4LoopbackAddress:     options.Inet4LoopbackAddress,
		Inet6LoopbackAddress:     options.Inet6LoopbackAddress,
		StrictRoute:              options.StrictRoute,
		Inet4RouteAddress:        options.Inet4RouteAddress,
		Inet6RouteAddress:        options.Inet6RouteAddress,
		Inet4RouteExcludeAddress: options.Inet4RouteExcludeAddress,
		Inet6RouteExcludeAddress: options.Inet6RouteExcludeAddress,
		IncludeInterface:         options.IncludeInterface,
		ExcludeInterface:         options.ExcludeInterface,
		BridgeInterface:          options.BridgeInterface,
		IncludeUID:               options.IncludeUID,
		ExcludeUID:               options.ExcludeUID,
		IncludeMACAddress:        options.IncludeMACAddress,
		ExcludeMACAddress:        options.ExcludeMACAddress,
	}, options.TableName, options.RedirectPort, nil
}

// ------------------------------------------------------------------------------------------------ judge flow protocol

const (
	judgeFlowRequestHeaderSize = 50
	judgeFlowResponseSize      = 9
	judgeFlowMaxPacketSize     = 65535
	judgeFlowMaxInflight       = 256
	judgeFlowResponseTimeout   = 4 * time.Second

	judgeFlowFlagSourceIPv4      = 1 << 0
	judgeFlowFlagDestinationIPv4 = 1 << 1
)

type judgeFlowServer struct {
	conn        net.Conn
	handler     tun.AutoRedirectHandler
	writeAccess sync.Mutex
	inflight    chan struct{}
}

func newJudgeFlowServer(conn net.Conn, handler tun.AutoRedirectHandler) *judgeFlowServer {
	server := &judgeFlowServer{
		conn:     conn,
		handler:  handler,
		inflight: make(chan struct{}, judgeFlowMaxInflight),
	}
	go server.loopRead()
	return server
}

func (s *judgeFlowServer) Close() error { return s.conn.Close() }

func (s *judgeFlowServer) loopRead() {
	var header [judgeFlowRequestHeaderSize]byte
	for {
		_, err := io.ReadFull(s.conn, header[:])
		if err != nil {
			_ = s.conn.Close()
			return
		}
		requestID := binary.BigEndian.Uint64(header[0:8])
		network := header[8]
		flags := header[9]
		var sourceAddr netip.Addr
		if flags&judgeFlowFlagSourceIPv4 != 0 {
			sourceAddr = netip.AddrFrom4([4]byte(header[22:26]))
		} else {
			sourceAddr = netip.AddrFrom16([16]byte(header[10:26]))
		}
		source := netip.AddrPortFrom(sourceAddr, binary.BigEndian.Uint16(header[26:28]))
		var destinationAddr netip.Addr
		if flags&judgeFlowFlagDestinationIPv4 != 0 {
			destinationAddr = netip.AddrFrom4([4]byte(header[40:44]))
		} else {
			destinationAddr = netip.AddrFrom16([16]byte(header[28:44]))
		}
		destination := netip.AddrPortFrom(destinationAddr, binary.BigEndian.Uint16(header[44:46]))
		packetLen := binary.BigEndian.Uint32(header[46:50])
		if packetLen > judgeFlowMaxPacketSize {
			_ = s.conn.Close()
			return
		}
		var firstPacket []byte
		if packetLen > 0 {
			firstPacket = make([]byte, packetLen)
			_, err = io.ReadFull(s.conn, firstPacket)
			if err != nil {
				_ = s.conn.Close()
				return
			}
		}
		select {
		case s.inflight <- struct{}{}:
			go func() {
				defer func() { <-s.inflight }()
				s.handleRequest(requestID, network, source, destination, firstPacket)
			}()
		default:
			// Too many concurrent queries: fail open with Accept rather than spawning unbounded goroutines.
			if writeErr := s.writeResponse(requestID, tun.ActionAccept); writeErr != nil {
				_ = s.conn.Close()
				return
			}
		}
	}
}

func (s *judgeFlowServer) writeResponse(requestID uint64, action tun.FlowAction) error {
	var response [judgeFlowResponseSize]byte
	binary.BigEndian.PutUint64(response[0:8], requestID)
	response[8] = uint8(action)
	s.writeAccess.Lock()
	_, err := s.conn.Write(response[:])
	s.writeAccess.Unlock()
	return err
}

func (s *judgeFlowServer) handleRequest(requestID uint64, network uint8, source netip.AddrPort, destination netip.AddrPort, firstPacket []byte) {
	defer func() {
		if r := recover(); r != nil {
			// A panic in the app's flow judge would otherwise kill the whole process; fail open.
			pump.push(LogLevelError, fmt.Sprintf("auto-redirect judge handler panic: %v", r))
			if err := s.writeResponse(requestID, tun.ActionAccept); err != nil {
				_ = s.conn.Close()
			}
		}
	}()
	verdict := s.handler.JudgeFlow(network, source, destination, firstPacket)
	if err := s.writeResponse(requestID, verdict.Action); err != nil {
		_ = s.conn.Close()
	}
}

type judgeFlowClient struct {
	conn          net.Conn
	writeAccess   sync.Mutex
	pendingAccess sync.Mutex
	pending       map[uint64]chan tun.FlowAction
	closed        bool
	closeErr      error
	nextID        atomic.Uint64
}

func newJudgeFlowClient(conn net.Conn) *judgeFlowClient {
	client := &judgeFlowClient{conn: conn, pending: make(map[uint64]chan tun.FlowAction)}
	go client.loopRead()
	return client
}

func (c *judgeFlowClient) Close() error {
	c.failAll(net.ErrClosed)
	return c.conn.Close()
}

func (c *judgeFlowClient) failAll(err error) {
	c.pendingAccess.Lock()
	if !c.closed {
		c.closed = true
		c.closeErr = err
		for id, ch := range c.pending {
			close(ch)
			delete(c.pending, id)
		}
	}
	c.pendingAccess.Unlock()
}

func (c *judgeFlowClient) closeError() error {
	c.pendingAccess.Lock()
	defer c.pendingAccess.Unlock()
	if c.closeErr != nil {
		return c.closeErr
	}
	return net.ErrClosed
}

func (c *judgeFlowClient) loopRead() {
	var response [judgeFlowResponseSize]byte
	for {
		_, err := io.ReadFull(c.conn, response[:])
		if err != nil {
			c.failAll(err)
			_ = c.conn.Close()
			return
		}
		requestID := binary.BigEndian.Uint64(response[0:8])
		action := tun.FlowAction(response[8])
		c.pendingAccess.Lock()
		ch, ok := c.pending[requestID]
		if ok {
			delete(c.pending, requestID)
		}
		c.pendingAccess.Unlock()
		if ok {
			ch <- action
		}
	}
}

func (c *judgeFlowClient) JudgeFlow(network uint8, source netip.AddrPort, destination netip.AddrPort, firstPacket []byte) (tun.FlowAction, error) {
	requestID := c.nextID.Add(1)
	responseChan := make(chan tun.FlowAction, 1)
	c.pendingAccess.Lock()
	if c.closed {
		err := c.closeErr
		c.pendingAccess.Unlock()
		if err == nil {
			err = net.ErrClosed
		}
		return 0, err
	}
	c.pending[requestID] = responseChan
	c.pendingAccess.Unlock()

	var header [judgeFlowRequestHeaderSize]byte
	binary.BigEndian.PutUint64(header[0:8], requestID)
	header[8] = network
	var flags uint8
	if source.Addr().Is4() {
		flags |= judgeFlowFlagSourceIPv4
	}
	if destination.Addr().Is4() {
		flags |= judgeFlowFlagDestinationIPv4
	}
	header[9] = flags
	sourceBytes := source.Addr().As16()
	copy(header[10:26], sourceBytes[:])
	binary.BigEndian.PutUint16(header[26:28], source.Port())
	destinationBytes := destination.Addr().As16()
	copy(header[28:44], destinationBytes[:])
	binary.BigEndian.PutUint16(header[44:46], destination.Port())
	if len(firstPacket) > judgeFlowMaxPacketSize {
		firstPacket = firstPacket[:judgeFlowMaxPacketSize]
	}
	binary.BigEndian.PutUint32(header[46:50], uint32(len(firstPacket)))

	c.writeAccess.Lock()
	var err error
	if len(firstPacket) == 0 {
		_, err = c.conn.Write(header[:])
	} else {
		buffers := net.Buffers{header[:], firstPacket}
		_, err = buffers.WriteTo(c.conn)
	}
	c.writeAccess.Unlock()
	if err != nil {
		c.pendingAccess.Lock()
		delete(c.pending, requestID)
		c.pendingAccess.Unlock()
		c.failAll(err)
		_ = c.conn.Close()
		return 0, err
	}

	timer := time.NewTimer(judgeFlowResponseTimeout)
	defer timer.Stop()
	select {
	case action, ok := <-responseChan:
		if !ok {
			return 0, c.closeError()
		}
		return action, nil
	case <-timer.C:
		c.pendingAccess.Lock()
		_, stillPending := c.pending[requestID]
		if stillPending {
			delete(c.pending, requestID)
		}
		c.pendingAccess.Unlock()
		if !stillPending {
			// The reader already removed the entry; its buffered send cannot block, so consume it if present.
			select {
			case action, ok := <-responseChan:
				if ok {
					return action, nil
				}
				return 0, c.closeError()
			default:
			}
		}
		return 0, E.New("judge flow response timed out")
	}
}

// ------------------------------------------------------------------------------------------------ helper process

const rootHelperReadyTimeout = 20 * time.Second

type rootHelperProcess struct {
	cmd        *exec.Cmd
	exited     chan struct{}
	err        error
	outputLock sync.Mutex
	output     []string
	stopOnce   sync.Once
}

func (p *rootHelperProcess) addLine(line string) {
	line = strings.TrimSpace(line)
	if line == "" {
		return
	}
	p.outputLock.Lock()
	p.output = append(p.output, line)
	if len(p.output) > 24 {
		p.output = p.output[len(p.output)-24:]
	}
	p.outputLock.Unlock()
}

func (p *rootHelperProcess) lastOutput() string {
	p.outputLock.Lock()
	defer p.outputLock.Unlock()
	return strings.Join(p.output, "\n")
}

func (p *rootHelperProcess) waitErr() error {
	p.outputLock.Lock()
	defer p.outputLock.Unlock()
	return p.err
}

func (p *rootHelperProcess) drain(pipe io.ReadCloser) {
	scanner := bufio.NewScanner(pipe)
	scanner.Buffer(make([]byte, 4096), 256*1024)
	for scanner.Scan() {
		line := scanner.Text()
		p.addLine(line)
		if trimmed := strings.TrimSpace(line); trimmed != "" {
			// The app's :bg process installs the log sink; the helper itself has none.
			pump.push(LogLevelInfo, "auto-redirect: "+trimmed)
		}
	}
}

// killGroup terminates the helper's own process group (su + app_process) so no root child is
// left running; falls back to killing the direct child when the group is gone or unsupported.
func (p *rootHelperProcess) killGroup() {
	if p.cmd == nil || p.cmd.Process == nil {
		return
	}
	select {
	case <-p.exited:
		return
	default:
	}
	pid := p.cmd.Process.Pid
	if pid > 0 {
		if err := syscall.Kill(-pid, syscall.SIGKILL); err == nil {
			return
		}
	}
	_ = p.cmd.Process.Kill()
}

func (p *rootHelperProcess) stop(timeout time.Duration) {
	p.stopOnce.Do(func() {
		select {
		case <-p.exited:
			return
		default:
		}
		timer := time.NewTimer(timeout)
		defer timer.Stop()
		select {
		case <-p.exited:
			return
		case <-timer.C:
			p.killGroup()
		}
		select {
		case <-p.exited:
		case <-time.After(2 * time.Second):
		}
	})
}

func findRootSu() string {
	if path, err := exec.LookPath("su"); err == nil && path != "" {
		return path
	}
	for _, candidate := range []string{
		"/system/bin/su",
		"/system/xbin/su",
		"/sbin/su",
		"/debug_ramdisk/su",
		"/data/adb/ksu/bin/su",
		"/data/adb/ap/bin/su",
	} {
		if info, err := os.Stat(candidate); err == nil && !info.IsDir() {
			return candidate
		}
	}
	return ""
}

func shellQuote(value string) string {
	if value == "" {
		return "''"
	}
	return "'" + strings.ReplaceAll(value, "'", "'\\''") + "'"
}

func rootHelperCommand(mode, arg string) (string, error) {
	if sApkPath == "" || sNativeLibraryDir == "" {
		return "", E.New("root helper paths are not configured")
	}
	libPath := filepath.Join(sNativeLibraryDir, "libthrone.so")
	if _, err := os.Stat(libPath); err != nil {
		return "", E.Cause(err, "root helper native library not found: ", libPath)
	}
	// Env assignments must precede `exec` (exec is a shell builtin, not an env wrapper); they
	// are inherited by app_process and `exec` removes the su shell so killing su cannot orphan it.
	return "LD_LIBRARY_PATH=" + shellQuote(sNativeLibraryDir) +
		" CLASSPATH=" + shellQuote(sApkPath) +
		" exec /system/bin/app_process /system/bin io.nekohasekai.sagernet.root.RootHelper " +
		shellQuote(libPath) + " " + shellQuote(mode) + " " + shellQuote(arg), nil
}

func launchRootHelper(mode, arg string) (*rootHelperProcess, error) {
	suPath := findRootSu()
	if suPath == "" {
		return nil, E.New("root access unavailable: su not found (auto_redirect/eBPF require uid 0)")
	}
	command, err := rootHelperCommand(mode, arg)
	if err != nil {
		return nil, err
	}
	// Place the helper in its own process group so stop() can kill the whole group without
	// touching unrelated processes.
	cmd := exec.Command(suPath, "-c", command)
	cmd.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return nil, E.Cause(err, "root helper stdout pipe")
	}
	stderr, err := cmd.StderrPipe()
	if err != nil {
		return nil, E.Cause(err, "root helper stderr pipe")
	}
	if err := cmd.Start(); err != nil {
		return nil, E.Cause(err, "start root helper")
	}
	process := &rootHelperProcess{cmd: cmd, exited: make(chan struct{})}
	var drains sync.WaitGroup
	drains.Add(2)
	go func() {
		defer drains.Done()
		process.drain(stdout)
	}()
	go func() {
		defer drains.Done()
		process.drain(stderr)
	}()
	go func() {
		// Drain both pipes to EOF before calling Wait: Wait closes the pipe ends as soon as the child is
		// reaped, which can drop the helper's final output (the failure reason) before the readers see it.
		// EOF arrives once the helper and anything it handed the streams to has exited.
		drains.Wait()
		waitErr := cmd.Wait()
		process.outputLock.Lock()
		process.err = waitErr
		process.outputLock.Unlock()
		close(process.exited)
	}()
	return process, nil
}

// ------------------------------------------------------------------------------------------------ app side session

// rootAutoRedirectAccess serialises session creation with post-crash kernel cleanup: a cleanup
// runs only when no live session exists, and a new session waits for any in-flight cleanup to
// finish (that new session's Start() reclaims stale rules itself anyway).
var (
	rootAutoRedirectAccess   sync.Mutex
	rootAutoRedirectSessions int
)

type rootAutoRedirectSession struct {
	conn          *net.UnixConn
	judgeServe    *judgeFlowServer
	process       *rootHelperProcess
	routeSetFD    func() (int, error)
	onHelperExit  func(string)
	options       adapter.AutoRedirectOptions
	access        sync.Mutex
	closed        bool
	resourcesOnce sync.Once
}

func (s *rootAutoRedirectSession) closeResources() {
	s.resourcesOnce.Do(func() {
		// The session was counted in createPlatformAutoRedirect before it was handed out, so
		// resourcesOnce guarantees the active-session count is decremented exactly once.
		rootAutoRedirectAccess.Lock()
		rootAutoRedirectSessions--
		rootAutoRedirectAccess.Unlock()
		_ = s.conn.Close()
		if s.judgeServe != nil {
			_ = s.judgeServe.Close()
		}
		if s.process != nil {
			s.process.stop(3 * time.Second)
		}
	})
}

func (s *rootAutoRedirectSession) helperExitDetail() string {
	var detail strings.Builder
	if err := s.process.waitErr(); err != nil {
		detail.WriteString(err.Error())
	} else {
		detail.WriteString("code=0")
	}
	if output := strings.TrimSpace(s.process.lastOutput()); output != "" {
		if len(output) > 2000 {
			output = output[len(output)-2000:]
		}
		detail.WriteString("; ")
		detail.WriteString(output)
	}
	return detail.String()
}

// superviseHelper watches the helper process for the lifetime of the session. An exit without a
// Close request (crash, OOM kill, panic) tears down the app-side session and reports the failure so
// the service stops instead of staying Connected with no data path. Close sets closed first, so an
// intentional shutdown is not reported.
func (s *rootAutoRedirectSession) superviseHelper() {
	if s.process == nil {
		return
	}
	<-s.process.exited
	s.access.Lock()
	if s.closed {
		s.access.Unlock()
		return
	}
	s.closed = true
	s.access.Unlock()
	detail := s.helperExitDetail()
	s.closeResources()
	// The dead helper could not run its own cleanup (SIGKILL/OOM kill/panic), so kernel rules may
	// still be in place. Run a cleanup helper in the background without blocking the exit callback.
	go s.cleanupAfterCrash()
	if s.onHelperExit == nil {
		return
	}
	func() {
		defer func() {
			if r := recover(); r != nil {
				pump.push(LogLevelError, fmt.Sprintf("auto-redirect exit callback panic: %v", r))
			}
		}()
		s.onHelperExit(detail)
	}()
}

// cleanupAfterCrash removes the kernel auto-redirect state (iptables chains and jumps, nfqueue
// rules, policy routing rules/routes) left behind when the helper process died without running its
// own cleanup (SIGKILL, OOM kill, panic). It launches a short-lived root helper in the
// "auto_redirect_cleanup" mode with the session options, and never panics on the supervisor path.
func (s *rootAutoRedirectSession) cleanupAfterCrash() {
	defer func() {
		if r := recover(); r != nil {
			pump.push(LogLevelError, fmt.Sprintf("auto-redirect crash cleanup panic: %v", r))
		}
	}()
	rootAutoRedirectAccess.Lock()
	defer rootAutoRedirectAccess.Unlock()
	if rootAutoRedirectSessions > 0 {
		// Another session is already active; its Start() cleans up stale rules before installing
		// its own, so a concurrent cleanup must not run alongside it.
		pump.push(LogLevelInfo, "auto-redirect: skipped crash cleanup, another session is active")
		return
	}
	if sBasePath == "" {
		pump.push(LogLevelWarn, "auto-redirect: cannot run crash cleanup: app path is not configured")
		return
	}
	content, err := encodeAutoRedirectOptions(s.options)
	if err != nil {
		pump.push(LogLevelError, fmt.Sprintf("auto-redirect: encode crash cleanup options: %v", err))
		return
	}
	cleanupPath := filepath.Join(sBasePath, fmt.Sprintf("ar-cleanup-%d.json", time.Now().UnixNano()))
	if err = os.WriteFile(cleanupPath, content, 0o600); err != nil {
		pump.push(LogLevelError, fmt.Sprintf("auto-redirect: write crash cleanup options: %v", err))
		return
	}
	defer func() {
		if removeErr := os.Remove(cleanupPath); removeErr != nil && !os.IsNotExist(removeErr) {
			pump.push(LogLevelWarn, fmt.Sprintf("auto-redirect: remove crash cleanup options %s: %v", cleanupPath, removeErr))
		}
	}()
	process, err := launchRootHelper("auto_redirect_cleanup", cleanupPath)
	if err != nil {
		pump.push(LogLevelError, fmt.Sprintf("auto-redirect: launch crash cleanup helper: %v", err))
		return
	}
	timer := time.NewTimer(30 * time.Second)
	defer timer.Stop()
	select {
	case <-process.exited:
	case <-timer.C:
		pump.push(LogLevelWarn, "auto-redirect: crash cleanup helper timed out, killing it")
		process.stop(2 * time.Second)
	}
	if waitErr := process.waitErr(); waitErr != nil {
		pump.push(LogLevelWarn, fmt.Sprintf("auto-redirect: crash cleanup helper failed: %v; output: %s", waitErr, process.lastOutput()))
	}
}

// rootHelperExitError describes a helper that exited before connecting. E.Cause panics on a nil
// cause (the sing exceptions package), so a helper that exits with status 0 is described with E.New:
// it must fail the start cleanly instead of aborting the core process in a restart loop.
func rootHelperExitError(waitErr error, output string) error {
	if output != "" {
		return E.New("root helper exited before connecting: ", output)
	}
	if waitErr == nil {
		return E.New("root helper exited before connecting with exit status 0 and no output")
	}
	return E.Cause(waitErr, "root helper exited before connecting (root permission denied?)")
}

func createPlatformAutoRedirect(options adapter.AutoRedirectOptions, onHelperExit func(string)) (adapter.AutoRedirectSession, error) {
	if sBasePath == "" {
		return nil, E.New("root auto-redirect: app path is not configured")
	}
	// Hold the access lock for the whole handshake so an in-flight post-crash cleanup finishes first;
	// the session counter is only incremented once the session is about to be handed out.
	rootAutoRedirectAccess.Lock()
	defer rootAutoRedirectAccess.Unlock()
	// Remove sockets and cleanup option files left by a previous process that was killed before it
	// could shut down (ar-*.sock / ar-cleanup-*.json). Only one session exists at a time and this
	// runs before this session's own socket is created, so the removals cannot hit live state.
	for _, pattern := range []string{"ar-*.sock", "ar-cleanup-*.json"} {
		matches, globErr := filepath.Glob(filepath.Join(sBasePath, pattern))
		if globErr != nil {
			pump.push(LogLevelWarn, fmt.Sprintf("auto-redirect: glob stale %s: %v", pattern, globErr))
			continue
		}
		for _, match := range matches {
			if removeErr := os.Remove(match); removeErr != nil && !os.IsNotExist(removeErr) {
				pump.push(LogLevelWarn, fmt.Sprintf("auto-redirect: remove stale %s: %v", match, removeErr))
			}
		}
	}
	sockPath := filepath.Join(sBasePath, fmt.Sprintf("ar-%d.sock", time.Now().UnixNano()))
	_ = os.Remove(sockPath)
	listener, err := net.ListenUnix("unix", &net.UnixAddr{Name: sockPath, Net: "unix"})
	if err != nil {
		return nil, E.Cause(err, "listen auto-redirect helper socket")
	}
	cleanupListener := func() {
		_ = listener.Close()
		_ = os.Remove(sockPath)
	}
	defer cleanupListener()
	// The helper runs as uid 0 while the app's filesDir is 0700 (owned by the app uid), so the
	// socket is made world-accessible to let the privileged helper connect to it (same model as
	// other local VPN helpers). Only this short-lived socket lives here; it is removed on close.
	_ = os.Chmod(sockPath, 0o666)

	process, err := launchRootHelper("auto_redirect", sockPath)
	if err != nil {
		return nil, err
	}

	type acceptResult struct {
		conn *net.UnixConn
		err  error
	}
	acceptCh := make(chan acceptResult, 1)
	go func() {
		conn, acceptErr := listener.AcceptUnix()
		acceptCh <- acceptResult{conn: conn, err: acceptErr}
	}()
	var conn *net.UnixConn
	select {
	case result := <-acceptCh:
		if result.err != nil {
			process.stop(2 * time.Second)
			return nil, E.Cause(result.err, "accept auto-redirect helper")
		}
		conn = result.conn
	case <-process.exited:
		_ = listener.Close()
		<-acceptCh
		output := process.lastOutput()
		waitErr := process.waitErr()
		return nil, rootHelperExitError(waitErr, output)
	case <-time.After(rootHelperReadyTimeout):
		_ = listener.Close()
		process.stop(2 * time.Second)
		return nil, E.New("timed out waiting for root helper; grant root permission and retry")
	}
	_ = conn.SetDeadline(time.Now().Add(30 * time.Second))

	cleanupFds := func(fds ...int) {
		for _, fd := range fds {
			if fd >= 0 {
				_ = unix.Close(fd)
			}
		}
	}

	pair, err := unix.Socketpair(unix.AF_UNIX, unix.SOCK_STREAM|unix.SOCK_CLOEXEC, 0)
	if err != nil {
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, E.Cause(err, "create judge flow socketpair")
	}
	judgeFile := os.NewFile(uintptr(pair[0]), "judge-flow-server")
	if judgeFile == nil {
		cleanupFds(pair[0], pair[1])
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, E.New("create judge flow server file")
	}
	serverConn, err := net.FileConn(judgeFile)
	_ = judgeFile.Close()
	if err != nil {
		cleanupFds(pair[1])
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, E.Cause(err, "open judge flow server socket")
	}
	judgeServer := newJudgeFlowServer(serverConn, options.Handler)

	listenerFD, err := options.RedirectListenerFileDescriptor()
	if err != nil {
		_ = judgeServer.Close()
		cleanupFds(pair[1])
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, E.Cause(err, "get redirect listener fd")
	}
	routeFD, err := options.RouteAddressSetFileDescriptor()
	if err != nil {
		cleanupFds(listenerFD)
		_ = judgeServer.Close()
		cleanupFds(pair[1])
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, E.Cause(err, "get route address set fd")
	}

	encodedOptions, err := encodeAutoRedirectOptions(options)
	if err != nil {
		cleanupFds(listenerFD, routeFD, pair[1])
		_ = judgeServer.Close()
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, err
	}
	payload := make([]byte, 4+len(encodedOptions))
	binary.BigEndian.PutUint32(payload[:4], uint32(len(encodedOptions)))
	copy(payload[4:], encodedOptions)
	oob := unix.UnixRights(pair[1], listenerFD, routeFD)
	n, _, err := conn.WriteMsgUnix(payload, oob, nil)
	// SCM_RIGHTS duplicated all descriptors into the helper socket; our copies are no longer needed.
	cleanupFds(pair[1], listenerFD, routeFD)
	if err != nil {
		_ = judgeServer.Close()
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, E.Cause(err, "send auto-redirect options to root helper")
	}
	if n != len(payload) {
		_ = judgeServer.Close()
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, io.ErrShortWrite
	}
	if err := readRootHelperResult(conn); err != nil {
		_ = judgeServer.Close()
		_ = conn.Close()
		process.stop(2 * time.Second)
		return nil, E.Cause(err, "root auto-redirect failed")
	}
	_ = conn.SetDeadline(time.Time{})
	session := &rootAutoRedirectSession{
		conn:         conn,
		judgeServe:   judgeServer,
		process:      process,
		routeSetFD:   options.RouteAddressSetFileDescriptor,
		onHelperExit: onHelperExit,
		options:      options,
	}
	rootAutoRedirectSessions++
	go session.superviseHelper()
	return session, nil
}

func (s *rootAutoRedirectSession) UpdateRouteAddressSet() error {
	s.access.Lock()
	defer s.access.Unlock()
	if s.closed {
		return net.ErrClosed
	}
	if s.routeSetFD == nil {
		return E.New("route address set descriptor unavailable")
	}
	fd, err := s.routeSetFD()
	if err != nil {
		return E.Cause(err, "get route address set fd")
	}
	defer unix.Close(fd)
	_ = s.conn.SetDeadline(time.Now().Add(15 * time.Second))
	defer s.conn.SetDeadline(time.Time{})
	n, _, err := s.conn.WriteMsgUnix([]byte{1}, unix.UnixRights(fd), nil)
	if err != nil {
		return err
	}
	if n != 1 {
		return io.ErrShortWrite
	}
	return readRootHelperResult(s.conn)
}

func (s *rootAutoRedirectSession) Close() error {
	s.access.Lock()
	if s.closed {
		s.access.Unlock()
		return nil
	}
	s.closed = true
	s.access.Unlock()
	var closeErr error
	acknowledged := false
	_ = s.conn.SetDeadline(time.Now().Add(15 * time.Second))
	if _, err := s.conn.Write([]byte{2}); err == nil {
		closeErr = readRootHelperResult(s.conn)
		acknowledged = closeErr == nil
	}
	s.closeResources()
	if !acknowledged {
		// The helper never confirmed that it removed its kernel rules, and closeResources has stopped it, so
		// whatever it left behind is reclaimed the way an unexpected exit's leftovers are. superviseHelper cannot
		// do it: it returns early once Close has set closed. The cleanup waits for the helper to be really gone,
		// so it never races one that is still running.
		go func() {
			select {
			case <-s.process.exited:
				s.cleanupAfterCrash()
			case <-time.After(15 * time.Second):
				pump.push(LogLevelWarn, "auto-redirect: helper still running after close; skipping crash cleanup")
			}
		}()
	}
	return closeErr
}

// ------------------------------------------------------------------------------------------------ helper side

func writeRootHelperResult(conn net.Conn, resultErr error) error {
	var status byte
	message := ""
	if resultErr != nil {
		status = 1
		message = resultErr.Error()
	}
	var header [5]byte
	header[0] = status
	binary.BigEndian.PutUint32(header[1:], uint32(len(message)))
	if _, err := conn.Write(header[:]); err != nil {
		return err
	}
	if message != "" {
		_, err := io.WriteString(conn, message)
		return err
	}
	return nil
}

func readRootHelperResult(conn net.Conn) error {
	var header [5]byte
	if _, err := io.ReadFull(conn, header[:]); err != nil {
		return err
	}
	length := binary.BigEndian.Uint32(header[1:])
	if length > 1<<20 {
		return E.New("root helper reply too large")
	}
	message := make([]byte, length)
	if _, err := io.ReadFull(conn, message); err != nil {
		return err
	}
	if header[0] != 0 {
		if len(message) == 0 {
			return E.New("root helper failed")
		}
		return E.New(string(message))
	}
	return nil
}

func dialRootHelperSocket(socketPath string, timeout time.Duration) (*net.UnixConn, error) {
	deadline := time.Now().Add(timeout)
	var lastErr error
	for time.Now().Before(deadline) {
		conn, err := net.DialUnix("unix", nil, &net.UnixAddr{Name: socketPath, Net: "unix"})
		if err == nil {
			return conn, nil
		}
		lastErr = err
		time.Sleep(50 * time.Millisecond)
	}
	if lastErr == nil {
		lastErr = E.New("connect app auto-redirect socket timed out")
	}
	return nil, E.Cause(lastErr, "connect app auto-redirect socket")
}

func parseControlFDs(oob []byte) ([]int, error) {
	if len(oob) == 0 {
		return nil, nil
	}
	messages, err := unix.ParseSocketControlMessage(oob)
	if err != nil {
		return nil, err
	}
	var fds []int
	for i := range messages {
		rights, rightsErr := unix.ParseUnixRights(&messages[i])
		if rightsErr != nil {
			continue
		}
		fds = append(fds, rights...)
	}
	return fds, nil
}

func readInitialRedirectOptions(conn *net.UnixConn) ([]byte, []int, error) {
	buffer := make([]byte, 65536)
	oob := make([]byte, 1024)
	n, oobn, _, _, err := conn.ReadMsgUnix(buffer, oob)
	if err != nil {
		return nil, nil, err
	}
	fds, err := parseControlFDs(oob[:oobn])
	if err != nil {
		return nil, fds, err
	}
	if n < 4 {
		return nil, fds, E.New("auto-redirect options frame too short")
	}
	length := binary.BigEndian.Uint32(buffer[:4])
	if length > 16<<20 {
		return nil, fds, E.New("auto-redirect options too large")
	}
	payload := append([]byte(nil), buffer[4:n]...)
	if len(payload) < int(length) {
		rest := make([]byte, int(length)-len(payload))
		if _, err = io.ReadFull(conn, rest); err != nil {
			return nil, fds, err
		}
		payload = append(payload, rest...)
	}
	if len(payload) > int(length) {
		payload = payload[:length]
	}
	return payload, fds, nil
}

type rootRouteSetState struct {
	access  sync.Mutex
	fds     []int
	include []netip.Prefix
	exclude []netip.Prefix
	cached  bool
	closed  bool
}

func (r *rootRouteSetState) push(fd int) {
	r.access.Lock()
	if r.closed {
		_ = unix.Close(fd)
	} else {
		r.fds = append(r.fds, fd)
	}
	r.access.Unlock()
}

func (r *rootRouteSetState) read() ([]netip.Prefix, []netip.Prefix, error) {
	r.access.Lock()
	var fd = -1
	if len(r.fds) > 0 {
		fd = r.fds[0]
		r.fds = r.fds[1:]
	}
	r.access.Unlock()
	if fd >= 0 {
		file := os.NewFile(uintptr(fd), "route-address-set")
		include, exclude, err := srs.ReadRouteAddressSet(file)
		_ = file.Close()
		if err != nil {
			return nil, nil, err
		}
		r.access.Lock()
		r.include = include
		r.exclude = exclude
		r.cached = true
		r.access.Unlock()
		return include, exclude, nil
	}
	r.access.Lock()
	defer r.access.Unlock()
	if !r.cached {
		return nil, nil, E.New("route address set descriptor unavailable")
	}
	return slices.Clone(r.include), slices.Clone(r.exclude), nil
}

func (r *rootRouteSetState) closePending() {
	r.access.Lock()
	fds := r.fds
	r.fds = nil
	r.access.Unlock()
	for _, fd := range fds {
		_ = unix.Close(fd)
	}
}

func (r *rootRouteSetState) close() {
	r.access.Lock()
	r.closed = true
	fds := r.fds
	r.fds = nil
	r.access.Unlock()
	for _, fd := range fds {
		_ = unix.Close(fd)
	}
}

func runAutoRedirectHelper(socketPath string) error {
	conn, err := dialRootHelperSocket(socketPath, 10*time.Second)
	if err != nil {
		return err
	}
	defer conn.Close()

	payload, fds, err := readInitialRedirectOptions(conn)
	if err != nil {
		for _, fd := range fds {
			_ = unix.Close(fd)
		}
		return E.Cause(err, "receive auto-redirect options")
	}
	if len(fds) != 3 {
		for _, fd := range fds {
			_ = unix.Close(fd)
		}
		return E.New("expected 3 auto-redirect descriptors, got ", len(fds))
	}
	tunOptions, tableName, redirectPort, err := decodeAutoRedirectOptions(payload)
	if err != nil {
		for _, fd := range fds {
			_ = unix.Close(fd)
		}
		return err
	}

	judgeClientFD := fds[0]
	listenerFD := fds[1]
	routeFD := fds[2]
	judgeFile := os.NewFile(uintptr(judgeClientFD), "judge-flow-client")
	judgeConn, err := net.FileConn(judgeFile)
	_ = judgeFile.Close()
	if err != nil {
		_ = unix.Close(listenerFD)
		_ = unix.Close(routeFD)
		return E.Cause(err, "open judge flow client socket")
	}
	judgeClient := newJudgeFlowClient(judgeConn)
	routeState := &rootRouteSetState{}
	routeState.push(routeFD)

	var (
		autoRedirect   tun.AutoRedirect
		networkMonitor tun.NetworkUpdateMonitor
		cleanupOnce    sync.Once
		cleanupErr     error
		cleanupLogged  bool
		listenerClosed bool
	)
	cleanup := func() error {
		cleanupOnce.Do(func() {
			if autoRedirect != nil {
				cleanupErr = common.Close(autoRedirect)
			}
			if networkMonitor != nil {
				cleanupErr = E.Errors(cleanupErr, networkMonitor.Close())
			}
			if judgeClient != nil {
				cleanupErr = E.Errors(cleanupErr, judgeClient.Close())
			}
			routeState.close()
			if !listenerClosed && listenerFD >= 0 {
				listenerClosed = true
				_ = unix.Close(listenerFD)
			}
		})
		return cleanupErr
	}
	defer func() {
		if err := cleanup(); err != nil && !cleanupLogged {
			cleanupLogged = true
			fmt.Fprintln(os.Stderr, "root-helper auto_redirect cleanup failed: ", err)
		}
	}()

	// A start that failed answers only after its own cleanup: the app stops the helper as soon as it reads the
	// error, and whatever the failed Start installed must be gone before that. cleanupOnce makes the deferred
	// cleanup a no-op afterwards.
	failStart := func(err error) {
		if cleanupErr := cleanup(); cleanupErr != nil {
			cleanupLogged = true
			fmt.Fprintln(os.Stderr, "root-helper auto_redirect cleanup failed: ", cleanupErr)
		}
		_ = writeRootHelperResult(conn, err)
	}

	autoRedirectLogger := &rootAutoRedirectLogger{}
	tunOptions.AutoRedirectMarkMode = true
	tunOptions.Logger = autoRedirectLogger
	networkMonitor, err = tun.NewNetworkUpdateMonitor(autoRedirectLogger)
	if err != nil {
		failStart(err)
		return E.Cause(err, "create auto-redirect network monitor")
	}
	if err = networkMonitor.Start(); err != nil {
		failStart(err)
		return E.Cause(err, "start auto-redirect network monitor")
	}
	autoRedirect, err = tun.NewAutoRedirect(tun.AutoRedirectOptions{
		TunOptions:      tunOptions,
		Context:         context.Background(),
		Handler:         &rootAutoRedirectHandler{judgeClient: judgeClient, logger: autoRedirectLogger},
		Logger:          autoRedirectLogger,
		NetworkMonitor:  networkMonitor,
		InterfaceFinder: control.NewDefaultInterfaceFinder(),
		TableName:       tableName,
		CustomRedirectPort: func() int {
			return int(redirectPort)
		},
		CustomRedirectListenerFD: func() (int, error) {
			// sing-tun takes ownership of the descriptor returned here and closes it; hand out a dup
			// so listenerFD stays valid until the helper session is torn down.
			fd, dupErr := unix.Dup(listenerFD)
			if dupErr != nil {
				return -1, dupErr
			}
			return fd, nil
		},
		RouteAddressSet:   routeState.read,
		AndroidVPNService: true,
	})
	if err != nil {
		failStart(err)
		return E.Cause(err, "initialize auto-redirect")
	}
	if err = autoRedirect.Start(); err != nil {
		failStart(err)
		return E.Cause(err, "start auto-redirect")
	}
	if err = writeRootHelperResult(conn, nil); err != nil {
		return err
	}

	conn.SetReadDeadline(time.Time{})
	buffer := make([]byte, 16)
	oob := make([]byte, 128)
	for {
		n, oobn, _, _, readErr := conn.ReadMsgUnix(buffer, oob)
		if readErr != nil {
			return nil
		}
		if n < 1 {
			continue
		}
		switch buffer[0] {
		case 1:
			receivedFDs, fdErr := parseControlFDs(oob[:oobn])
			if fdErr != nil || len(receivedFDs) != 1 {
				for _, fd := range receivedFDs {
					_ = unix.Close(fd)
				}
				if fdErr == nil {
					fdErr = E.New("route address set update requires one descriptor")
				}
				if writeErr := writeRootHelperResult(conn, fdErr); writeErr != nil {
					return nil
				}
				continue
			}
			routeState.push(receivedFDs[0])
			updateErr := autoRedirect.UpdateRouteAddressSet()
			// If this configuration has no address filter sing-tun does not read the pipe; close any
			// descriptor that was not consumed instead of leaking one pipe per update.
			routeState.closePending()
			if writeErr := writeRootHelperResult(conn, updateErr); writeErr != nil {
				return nil
			}
		case 2:
			// Finish removing rules/queues before acknowledging close so the app never kills the helper
			// while netfilter cleanup is still in progress.
			cleanupErr = cleanup()
			cleanupLogged = cleanupErr != nil
			_ = writeRootHelperResult(conn, cleanupErr)
			return nil
		default:
			if writeErr := writeRootHelperResult(conn, E.New("unknown root helper command ", buffer[0])); writeErr != nil {
				return nil
			}
		}
	}
}

// runAutoRedirectCleanup removes kernel auto-redirect state (iptables chains/jumps, nfqueue, ip
// rules/routes) left behind by a helper that died without running its own cleanup. path points to
// a JSON file holding encodeAutoRedirectOptions output written by the app.
//
// It builds a tun.AutoRedirect instance but never calls Start(). Closing an instance that was
// never started is safe in sing-tun: redirectServer is nil; useNFTables is false on Android;
// unregisterNetworkCallback is a no-op with nil listeners; cleanupIPTables only deletes the
// chains owned by tableName (tableName+"-" prefix with a known suffix or cont/include/local/
// redirect-<n>) and first deletes the -j jumps to them from builtin chains; cleanupRedirectRoutes
// and cleanupBypassRoute return early because the route/table indexes are still 0;
// cleanupAndroidVPNServiceRules restores nothing because its rule/address lists are empty;
// nfqueueHandler is nil. Leftover ip rules/routes are harmless once the jumps are gone: nothing
// sets the fwmark any more so they never match, and the next Start() reclaims them.
func runAutoRedirectCleanup(path string) error {
	content, err := os.ReadFile(path)
	// Remove the options file (in the app's private dir) as soon as it has been read.
	_ = os.Remove(path)
	if err != nil {
		return E.Cause(err, "read auto-redirect cleanup options")
	}
	tunOptions, tableName, redirectPort, err := decodeAutoRedirectOptions(content)
	if err != nil {
		return err
	}
	autoRedirectLogger := &rootAutoRedirectLogger{}
	tunOptions.AutoRedirectMarkMode = true
	tunOptions.Logger = autoRedirectLogger
	autoRedirect, err := tun.NewAutoRedirect(tun.AutoRedirectOptions{
		TunOptions:      tunOptions,
		Context:         context.Background(),
		Handler:         &rootAutoRedirectCleanupHandler{},
		Logger:          autoRedirectLogger,
		NetworkMonitor:  nil,
		InterfaceFinder: control.NewDefaultInterfaceFinder(),
		TableName:       tableName,
		CustomRedirectPort: func() int {
			return int(redirectPort)
		},
		AndroidVPNService: true,
	})
	if err != nil {
		return E.Cause(err, "initialize auto-redirect cleanup")
	}
	return common.Close(autoRedirect)
}

// ------------------------------------------------------------------------------------------------ helper handlers

type rootAutoRedirectLogger struct{}

func (l *rootAutoRedirectLogger) write(level, message string) {
	fmt.Fprintln(os.Stderr, "root-helper auto_redirect [", level, "] ", message)
}

func (l *rootAutoRedirectLogger) Trace(args ...any) { l.write("trace", F.ToString(args...)) }
func (l *rootAutoRedirectLogger) Debug(args ...any) { l.write("debug", F.ToString(args...)) }
func (l *rootAutoRedirectLogger) Info(args ...any)  { l.write("info", F.ToString(args...)) }
func (l *rootAutoRedirectLogger) Warn(args ...any)  { l.write("warn", F.ToString(args...)) }
func (l *rootAutoRedirectLogger) Error(args ...any) { l.write("error", F.ToString(args...)) }
func (l *rootAutoRedirectLogger) Fatal(args ...any) { l.write("fatal", F.ToString(args...)) }
func (l *rootAutoRedirectLogger) Panic(args ...any) { l.write("panic", F.ToString(args...)) }

type rootAutoRedirectHandler struct {
	judgeClient *judgeFlowClient
	logger      *rootAutoRedirectLogger
}

func (h *rootAutoRedirectHandler) JudgeFlow(network uint8, source netip.AddrPort, destination netip.AddrPort, firstPacket []byte) (verdict tun.FlowVerdict) {
	defer func() {
		if r := recover(); r != nil {
			h.logger.Error("judge flow panic: ", r)
			verdict = tun.FlowVerdict{Action: tun.ActionAccept}
		}
	}()
	action, err := h.judgeClient.JudgeFlow(network, source, destination, firstPacket)
	if err != nil {
		if !E.IsClosedOrCanceled(err) {
			h.logger.Error("judge flow ", source, " -> ", destination, ": ", err)
		}
		return tun.FlowVerdict{Action: tun.ActionAccept}
	}
	return tun.FlowVerdict{Action: action}
}

func (h *rootAutoRedirectHandler) NewConnectionEx(ctx context.Context, conn net.Conn, source M.Socksaddr, destination M.Socksaddr, onClose N.CloseHandlerFunc) {
	_ = conn.Close()
}

func (h *rootAutoRedirectHandler) NewPacketConnectionEx(ctx context.Context, conn N.PacketConn, source M.Socksaddr, destination M.Socksaddr, onClose N.CloseHandlerFunc) {
	_ = conn.Close()
}

func (h *rootAutoRedirectHandler) NewDNSPacket(payload []byte, source M.Socksaddr, destination M.Socksaddr, writer N.PacketWriter) {
}

// rootAutoRedirectCleanupHandler is a no-op handler for the never-started cleanup instance; it can
// never receive traffic, so every method fails open/closes immediately.
type rootAutoRedirectCleanupHandler struct{}

func (h *rootAutoRedirectCleanupHandler) JudgeFlow(network uint8, source netip.AddrPort, destination netip.AddrPort, firstPacket []byte) tun.FlowVerdict {
	return tun.FlowVerdict{Action: tun.ActionAccept}
}

func (h *rootAutoRedirectCleanupHandler) NewConnectionEx(ctx context.Context, conn net.Conn, source M.Socksaddr, destination M.Socksaddr, onClose N.CloseHandlerFunc) {
	_ = conn.Close()
}

func (h *rootAutoRedirectCleanupHandler) NewPacketConnectionEx(ctx context.Context, conn N.PacketConn, source M.Socksaddr, destination M.Socksaddr, onClose N.CloseHandlerFunc) {
	_ = conn.Close()
}

func (h *rootAutoRedirectCleanupHandler) NewDNSPacket(payload []byte, source M.Socksaddr, destination M.Socksaddr, writer N.PacketWriter) {
}

func platformAutoRedirectSupported() bool { return true }

var (
	_ adapter.AutoRedirectSession = (*rootAutoRedirectSession)(nil)
	_ tun.AutoRedirectHandler     = (*rootAutoRedirectHandler)(nil)
	_ tun.AutoRedirectHandler     = (*rootAutoRedirectCleanupHandler)(nil)
	_ logger.Logger               = (*rootAutoRedirectLogger)(nil)
)
