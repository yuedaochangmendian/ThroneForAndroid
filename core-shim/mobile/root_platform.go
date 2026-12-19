//go:build linux || android

package mobile

import (
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	E "github.com/sagernet/sing/common/exceptions"
	"golang.org/x/sys/unix"
)

// rootHelperPlatform is the Go-side PlatformInterface for the minimal eBPF root helper box.
// The helper runs in its own app_process without an Android Context, so interfaces and the
// default-interface monitor come from procfs/net.Interfaces instead of the Java bridge.
type rootHelperPlatform struct {
	access  sync.Mutex
	watches []*rootInterfaceWatch
}

type rootInterfaceWatch struct {
	listener InterfaceUpdateListener
	stop     chan struct{}
	done     chan struct{}
}

func (p *rootHelperPlatform) LocalDNSTransport() LocalDNSTransport { return nil }

func (p *rootHelperPlatform) UsePlatformAutoDetectInterfaceControl() bool { return false }

func (p *rootHelperPlatform) AutoDetectInterfaceControl(fd int32) error { return nil }

func (p *rootHelperPlatform) OpenTun(options TunOptions) (int32, error) {
	return -1, E.New("root helper does not open a tun interface")
}

func (p *rootHelperPlatform) UseProcFS() bool { return false }

func (p *rootHelperPlatform) FindConnectionOwner(ipProtocol int32, sourceAddress string, sourcePort int32, destinationAddress string, destinationPort int32) (*ConnectionOwner, error) {
	return nil, E.New("connection owner lookup unsupported in root helper")
}

func (p *rootHelperPlatform) PackageNamesByUid(uid int32) (StringIterator, error) {
	return newIterator([]string{}), nil
}

func (p *rootHelperPlatform) StartDefaultInterfaceMonitor(listener InterfaceUpdateListener) error {
	watch := &rootInterfaceWatch{
		listener: listener,
		stop:     make(chan struct{}),
		done:     make(chan struct{}),
	}
	p.access.Lock()
	p.watches = append(p.watches, watch)
	p.access.Unlock()

	// Report the current default synchronously so the core's first dial already has an interface.
	lastIndex := int32(-1)
	if name, index, ok := detectRootDefaultInterface(); ok && index >= 0 {
		listener.UpdateDefaultInterface(name, int32(index), false, false)
		lastIndex = int32(index)
	}

	go func() {
		defer close(watch.done)
		ticker := time.NewTicker(2 * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-watch.stop:
				return
			case <-ticker.C:
				name, index, ok := detectRootDefaultInterface()
				if !ok {
					if lastIndex != -1 {
						lastIndex = -1
						listener.UpdateDefaultInterface("", -1, false, false)
					}
					continue
				}
				idx := int32(index)
				if idx != lastIndex {
					lastIndex = idx
					listener.UpdateDefaultInterface(name, idx, false, false)
				}
			}
		}
	}()
	return nil
}

func (p *rootHelperPlatform) CloseDefaultInterfaceMonitor(listener InterfaceUpdateListener) error {
	p.access.Lock()
	var target *rootInterfaceWatch
	for i, watch := range p.watches {
		if watch.listener == listener {
			target = watch
			p.watches = append(p.watches[:i], p.watches[i+1:]...)
			break
		}
	}
	p.access.Unlock()
	if target != nil {
		select {
		case <-target.stop:
		default:
			close(target.stop)
		}
		<-target.done
	}
	return nil
}

func (p *rootHelperPlatform) GetInterfaces() (NetworkInterfaceIterator, error) {
	interfaces, err := net.Interfaces()
	if err != nil {
		return nil, err
	}
	defaultName, _, hasDefault := detectRootDefaultInterface()
	result := make([]*NetworkInterface, 0, len(interfaces))
	for _, iface := range interfaces {
		// NetworkInterface.Flags is decoded as Linux IFF_* bits on the app side (linkFlags), while
		// net.Flags uses different bit positions (point-to-point is 0x8 here but loopback is 0x8 in
		// the kernel); translate bit by bit instead of casting so the kernel bitfield is reported.
		var flags uint32
		if iface.Flags&net.FlagUp != 0 {
			flags |= unix.IFF_UP
		}
		if iface.Flags&net.FlagBroadcast != 0 {
			flags |= unix.IFF_BROADCAST
		}
		if iface.Flags&net.FlagLoopback != 0 {
			flags |= unix.IFF_LOOPBACK
		}
		if iface.Flags&net.FlagPointToPoint != 0 {
			flags |= unix.IFF_POINTOPOINT
		}
		if iface.Flags&net.FlagRunning != 0 {
			flags |= unix.IFF_RUNNING
		}
		if iface.Flags&net.FlagMulticast != 0 {
			flags |= unix.IFF_MULTICAST
		}
		if flags&unix.IFF_UP == 0 {
			continue
		}
		var addresses []string
		if addrs, addrErr := iface.Addrs(); addrErr == nil {
			for _, addr := range addrs {
				addresses = append(addresses, addr.String())
			}
		}
		interfaceType := int32(InterfaceTypeOther)
		switch {
		case strings.HasPrefix(iface.Name, "wlan") || strings.Contains(iface.Name, "wifi"):
			interfaceType = InterfaceTypeWIFI
		case strings.HasPrefix(iface.Name, "rmnet") || strings.HasPrefix(iface.Name, "ccmni") || strings.HasPrefix(iface.Name, "pdp"):
			interfaceType = InterfaceTypeCellular
		case strings.HasPrefix(iface.Name, "eth"):
			interfaceType = InterfaceTypeEthernet
		}
		var gateways []string
		if hasDefault && iface.Name == defaultName {
			if gateway := rootDefaultGateway(); gateway != "" {
				gateways = append(gateways, gateway)
			}
		}
		result = append(result, &NetworkInterface{
			Index:     int32(iface.Index),
			MTU:       int32(iface.MTU),
			Name:      iface.Name,
			Addresses: newIterator(addresses),
			Flags:     int32(flags),
			Type:      interfaceType,
			DNSServer: newIterator([]string{}),
			Gateway:   newIterator(gateways),
			Metered:   false,
		})
	}
	return &rootNetworkInterfaceIterator{values: result}, nil
}

func (p *rootHelperPlatform) ReadWIFIState() *WIFIState { return nil }

func (p *rootHelperPlatform) ClearDNSCache() {}

func (p *rootHelperPlatform) SendNotification(notification *Notification) error { return nil }

func (p *rootHelperPlatform) CancelNotification(identifier string, typeID int32) error { return nil }

// The minimal eBPF helper box never starts an auto_redirect helper of its own.
func (p *rootHelperPlatform) ReportRootHelperExit(detail string) {}

type rootNetworkInterfaceIterator struct {
	values []*NetworkInterface
}

func (i *rootNetworkInterfaceIterator) HasNext() bool { return len(i.values) > 0 }

func (i *rootNetworkInterfaceIterator) Next() *NetworkInterface {
	if len(i.values) == 0 {
		return nil
	}
	next := i.values[0]
	i.values = i.values[1:]
	return next
}

// detectRootDefaultInterface picks the interface of the IPv4 default route from /proc/net/route,
// falling back to the first up non-loopback interface with an address.
func detectRootDefaultInterface() (string, int, bool) {
	if name := procDefaultRouteInterface(); name != "" {
		if iface, err := net.InterfaceByName(name); err == nil && iface.Flags&net.FlagUp != 0 {
			return iface.Name, iface.Index, true
		}
	}
	interfaces, err := net.Interfaces()
	if err != nil {
		return "", -1, false
	}
	for _, iface := range interfaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, addrErr := iface.Addrs()
		if addrErr != nil || len(addrs) == 0 {
			continue
		}
		return iface.Name, iface.Index, true
	}
	return "", -1, false
}

func procDefaultRouteInterface() string {
	content, err := os.ReadFile("/proc/net/route")
	if err != nil {
		return ""
	}
	lines := strings.Split(string(content), "\n")
	bestMetric := int64(-1)
	bestName := ""
	for _, line := range lines[1:] {
		fields := strings.Fields(line)
		if len(fields) < 8 {
			continue
		}
		if fields[1] != "00000000" {
			continue
		}
		flags, err := strconv.ParseInt(fields[3], 16, 32)
		if err != nil || flags&0x1 == 0 {
			continue
		}
		metric, _ := strconv.ParseInt(fields[6], 10, 64)
		if bestMetric < 0 || metric < bestMetric {
			bestMetric = metric
			bestName = fields[0]
		}
	}
	return bestName
}

func rootDefaultGateway() string {
	content, err := os.ReadFile("/proc/net/route")
	if err != nil {
		return ""
	}
	for _, line := range strings.Split(string(content), "\n")[1:] {
		fields := strings.Fields(line)
		if len(fields) < 8 || fields[1] != "00000000" {
			continue
		}
		flags, err := strconv.ParseInt(fields[3], 16, 32)
		if err != nil || flags&0x1 == 0 {
			continue
		}
		value, err := strconv.ParseUint(fields[2], 16, 32)
		if err != nil {
			continue
		}
		// /proc/net/route stores IPv4 in host byte order (little-endian on Android).
		addr := netip.AddrFrom4([4]byte{byte(value), byte(value >> 8), byte(value >> 16), byte(value >> 24)})
		return addr.String()
	}
	return ""
}
