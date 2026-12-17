package routetest

import "testing"

func TestParseCarriesRequestedInbound(t *testing.T) {
	query, err := Parse(Request{
		Domain:   "example.com",
		Port:     443,
		Network:  "tcp",
		Protocol: "none",
		Inbound:  " mixed-in ",
	})
	if err != nil {
		t.Fatalf("Parse: %v", err)
	}
	if query.Metadata.Inbound != "mixed-in" {
		t.Fatalf("Inbound = %q, want mixed-in", query.Metadata.Inbound)
	}
}

func TestParseWithoutInboundLeavesDefault(t *testing.T) {
	query, err := Parse(Request{Domain: "example.com", Port: 443, Network: "tcp", Protocol: "none"})
	if err != nil {
		t.Fatalf("Parse: %v", err)
	}
	if query.Metadata.Inbound != "" {
		t.Fatalf("Inbound = %q, want empty", query.Metadata.Inbound)
	}
}
