package mobile

import (
	"sync"

	"github.com/sagernet/sing-box/common/trafficcontrol"
)

// outboundTrafficCounter reproduces the throneproj Manager.TotalOutbound the fork does not carry: a
// per-outbound traffic counter fed by the traffic manager's connection observer (the same hook the
// fork's observability manager uses). One set of counters is shared by every connection of a tag and
// drained on each TotalOutbound call, so a caller reads the traffic since its previous call.
type outboundTrafficCounter struct {
	mu       sync.Mutex
	counters map[string]*trafficcontrol.TrafficCounters
}

func newOutboundTrafficCounter() *outboundTrafficCounter {
	return &outboundTrafficCounter{counters: make(map[string]*trafficcontrol.TrafficCounters)}
}

func (c *outboundTrafficCounter) forOutbound(outbound string) *trafficcontrol.TrafficCounters {
	c.mu.Lock()
	defer c.mu.Unlock()
	counters := c.counters[outbound]
	if counters == nil {
		counters = new(trafficcontrol.TrafficCounters)
		c.counters[outbound] = counters
	}
	return counters
}

// TrafficCounters is the observer callback the manager asks once per routed connection for the
// counters its byte counts go to; every connection of an outbound shares its tag's counters.
func (c *outboundTrafficCounter) TrafficCounters(metadata trafficcontrol.TrackerMetadata) *trafficcontrol.TrafficCounters {
	if metadata.Outbound == "" {
		return nil
	}
	return c.forOutbound(metadata.Outbound)
}

func (c *outboundTrafficCounter) ConnectionOpened(trafficcontrol.TrackerMetadata) {}

func (c *outboundTrafficCounter) ConnectionClosed(trafficcontrol.TrackerMetadata) {}

// TotalOutbound returns the traffic of [outbound] since the previous call and resets its counters.
func (c *outboundTrafficCounter) TotalOutbound(outbound string) (uplinkTotal int64, downlinkTotal int64) {
	c.mu.Lock()
	counters := c.counters[outbound]
	c.mu.Unlock()
	if counters == nil {
		return 0, 0
	}
	return counters.UploadBytes.Swap(0), counters.DownloadBytes.Swap(0)
}
