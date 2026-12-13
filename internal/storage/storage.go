// Package storage defines the provider-independent, read-only object store API.
package storage

import (
	"context"
	"errors"
	"net/http"
)

// ListPageSize is the remote batch size. A directory scan should not require
// a separate cloud request for every six rows displayed on the Kindle.
const ListPageSize = "200"

type Object struct {
	Key      string `json:"key"`
	Size     int64  `json:"size"`
	ETag     string `json:"etag"`
	Modified int64  `json:"modified"`
}

type Listing struct {
	Keys       []Object `json:"keys"`
	Folders    []string `json:"common_prefixes"`
	HasMore    bool     `json:"has_more"`
	NextMarker string   `json:"next_marker"`
}

// Store exposes read-only object operations. Markers are opaque.
// Callers close successful Head/Get response bodies; implementations may return
// http.NoBody for Head. Implementations must close bodies before returning errors.
type Store interface {
	List(ctx context.Context, prefix, marker string) (Listing, error)
	Head(ctx context.Context, key string) (*http.Response, error)
	Get(ctx context.Context, key string, offset int64, etag string) (*http.Response, error)
}

// WalkPages visits one directory, passing opaque continuation markers back
// unchanged. A partial directory must never be treated as a complete listing.
func WalkPages(ctx context.Context, store Store, prefix string, visit func(Listing) error) error {
	seen := make(map[string]bool)
	marker := ""
	for {
		if err := ctx.Err(); err != nil {
			return err
		}
		page, err := store.List(ctx, prefix, marker)
		if err != nil {
			return err
		}
		if err := visit(page); err != nil {
			return err
		}
		if !page.HasMore && page.NextMarker == "" {
			return nil
		}
		marker = page.NextMarker
		if marker == "" || seen[marker] {
			return errors.New("Remote pagination marker repeated or missing; try again")
		}
		seen[marker] = true
	}
}
