package mobile

import (
	"bufio"
	"encoding/binary"
	"encoding/hex"
	"fmt"
	"io"
	stdlog "log"
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"
	"unsafe"

	N "github.com/sagernet/sing/common/network"
)

// Copied from the fork's experimental/libbox/internal/procfs, which the module boundary keeps private.
var nativeEndian binary.ByteOrder

func init() {
	var x uint32 = 0x01020304
	if *(*byte)(unsafe.Pointer(&x)) == 0x01 {
		nativeEndian = binary.BigEndian
	} else {
		nativeEndian = binary.LittleEndian
	}
}

// Log a procfs read failure at most once per message per interval: a lookup runs for every new
// connection, so a missing or unreadable /proc/net entry must not flood the app log.
var (
	procfsLogAccess sync.Mutex
	procfsLastLog   = make(map[string]time.Time)
)

const procfsLogInterval = 30 * time.Second

func logProcfsFailure(format string, args ...any) {
	message := fmt.Sprintf(format, args...)
	now := time.Now()
	procfsLogAccess.Lock()
	if last, seen := procfsLastLog[message]; seen && now.Sub(last) < procfsLogInterval {
		procfsLogAccess.Unlock()
		return
	}
	procfsLastLog[message] = now
	procfsLogAccess.Unlock()
	stdlog.Printf("[Warning] procfs: %s", message)
}

type procNetColumns struct {
	local  int
	remote int
	state  int
	uid    int
}

func procNetColumnsOf(header []string) (procNetColumns, bool) {
	cols := procNetColumns{local: -1, remote: -1, state: -1, uid: -1}
	for index, name := range header {
		switch name {
		case "local_address":
			cols.local = index
		case "rem_address":
			cols.remote = index
		case "st":
			cols.state = index
		case "uid":
			cols.uid = index
		}
	}
	return cols, cols.local >= 0 && cols.remote >= 0 && cols.state >= 0 && cols.uid >= 0
}

func encodeProcAddress(addr netip.Addr, port uint16) string {
	if !addr.IsValid() {
		return ""
	}
	ip := addr.AsSlice()
	if len(ip) == 0 {
		return ""
	}
	var portBytes [2]byte
	binary.BigEndian.PutUint16(portBytes[:], port)
	return hex.EncodeToString(nativeEndianIP(net.IP(ip))) + ":" + hex.EncodeToString(portBytes[:])
}

// A UDP socket that only used sendto() keeps an all-zero remote address in /proc/net/udp; accept
// that shape as a fallback for UDP while still requiring a matching remote for connected sockets.
func isUnconnectedProcAddress(text string) bool {
	addr, port, found := strings.Cut(text, ":")
	return found && port == "0000" && strings.Trim(addr, "0") == ""
}

// A TCP socket in TIME_WAIT/CLOSE/LISTEN (or FIN_WAIT/LAST_ACK/CLOSING) no longer owns a live
// connection; matching one would attribute traffic to a stale uid. ESTABLISHED, SYN_SENT and
// CLOSE_WAIT are still owned by the application. UDP sockets are matched on the 5-tuple alone.
func procStateAllowed(network string, stateText string) bool {
	if network != N.NetworkTCP {
		return true
	}
	state, err := strconv.ParseUint(stateText, 16, 16)
	if err != nil {
		return false
	}
	switch state {
	case 0x01, 0x02, 0x08:
		return true
	default:
		return false
	}
}

// resolveSocketByProcSearch finds the uid owning the live socket matching the local address/port
// and, when present, the remote address/port. It degrades to -1 when procfs is unavailable and
// logs read failures (throttled) so a missing owner lookup is diagnosable.
func resolveSocketByProcSearch(network string, source, destination netip.AddrPort) int32 {
	if !source.Addr().IsValid() {
		return -1
	}
	path := "/proc/net/"
	switch network {
	case N.NetworkTCP:
		path += "tcp"
	case N.NetworkUDP:
		path += "udp"
	default:
		return -1
	}
	if source.Addr().Is6() {
		path += "6"
	}

	localKey := encodeProcAddress(source.Addr(), source.Port())
	if localKey == "" {
		return -1
	}
	remoteKey := ""
	if destination.Addr().IsValid() {
		remoteKey = encodeProcAddress(destination.Addr(), destination.Port())
	}

	file, err := os.Open(path)
	if err != nil {
		logProcfsFailure("open %s: %v", path, err)
		return -1
	}
	defer file.Close()

	reader := bufio.NewReader(file)
	headerLine, err := reader.ReadString('\n')
	if err != nil && (err != io.EOF || strings.TrimSpace(headerLine) == "") {
		logProcfsFailure("read header %s: %v", path, err)
		return -1
	}
	columns, ok := procNetColumnsOf(strings.Fields(headerLine))
	if !ok {
		logProcfsFailure("unexpected header in %s", path)
		return -1
	}

	for {
		line, readErr := reader.ReadString('\n')
		if fields := strings.Fields(line); len(fields) > columns.local &&
			len(fields) > columns.remote && len(fields) > columns.state && len(fields) > columns.uid {
			remoteMatches := remoteKey == "" || strings.EqualFold(remoteKey, fields[columns.remote]) ||
				(network == N.NetworkUDP && isUnconnectedProcAddress(fields[columns.remote]))
			if strings.EqualFold(localKey, fields[columns.local]) &&
				remoteMatches && procStateAllowed(network, fields[columns.state]) {
				if uid, parseErr := strconv.ParseInt(fields[columns.uid], 10, 32); parseErr == nil {
					return int32(uid)
				}
			}
		}
		if readErr != nil {
			if readErr != io.EOF {
				logProcfsFailure("read %s: %v", path, readErr)
			}
			return -1
		}
	}
}

func nativeEndianIP(ip net.IP) []byte {
	result := make([]byte, len(ip))

	for i := 0; i < len(ip); i += 4 {
		value := binary.BigEndian.Uint32(ip[i:])

		nativeEndian.PutUint32(result[i:], value)
	}

	return result
}
