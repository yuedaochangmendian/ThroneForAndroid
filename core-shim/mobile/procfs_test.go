package mobile

import (
	"testing"

	N "github.com/sagernet/sing/common/network"
)

func TestProcStateAllowed(t *testing.T) {
	tests := []struct {
		network string
		state   string
		want    bool
	}{
		{N.NetworkTCP, "01", true},  // ESTABLISHED
		{N.NetworkTCP, "02", true},  // SYN_SENT
		{N.NetworkTCP, "08", true},  // CLOSE_WAIT
		{N.NetworkTCP, "06", false}, // TIME_WAIT
		{N.NetworkTCP, "0A", false}, // LISTEN
		{N.NetworkTCP, "07", false}, // CLOSE
		{N.NetworkTCP, "zz", false},
		{N.NetworkUDP, "07", true}, // CLOSE (unconnected UDP)
	}
	for _, test := range tests {
		if got := procStateAllowed(test.network, test.state); got != test.want {
			t.Errorf("procStateAllowed(%q, %q) = %v, want %v", test.network, test.state, got, test.want)
		}
	}
}

func TestIsUnconnectedProcAddress(t *testing.T) {
	if !isUnconnectedProcAddress("00000000:0000") {
		t.Fatal("IPv4 all-zero remote address should be unconnected")
	}
	if !isUnconnectedProcAddress("00000000000000000000000000000000:0000") {
		t.Fatal("IPv6 all-zero remote address should be unconnected")
	}
	if isUnconnectedProcAddress("0100007F:0035") {
		t.Fatal("connected remote address must not be unconnected")
	}
	if isUnconnectedProcAddress("malformed") {
		t.Fatal("malformed remote address must not be unconnected")
	}
}
