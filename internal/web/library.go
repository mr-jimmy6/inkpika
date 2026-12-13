package web

import (
	"context"
	"errors"
	"sort"
	"strconv"
	"strings"
	"sync"

	"github.com/mr-jimmy6/inkpika/internal/storage"
)

const libraryPageSize = 6

// Retain only the current directory. Download status is checked on each page
// request so a newly saved book is visible without another cloud scan.
type libraryCache struct {
	mu      sync.Mutex
	prefix  string
	listing *storage.Listing
}

func (s *Server) libraryPage(ctx context.Context, prefix string, offset int, refresh bool) (storage.Listing, error) {
	cache := &s.library
	cache.mu.Lock()
	defer cache.mu.Unlock()
	if refresh || cache.listing == nil || cache.prefix != prefix {
		listing, err := s.readFolder(ctx, prefix)
		if err != nil {
			return storage.Listing{}, err
		}
		cache.prefix, cache.listing = prefix, &listing
	}
	folders, files := cache.listing.Folders, cache.listing.Keys
	total := len(folders) + len(files)
	if offset > 0 && offset >= total {
		return storage.Listing{}, errors.New("Invalid library page; refresh the folder")
	}
	end := min(offset+libraryPageSize, total)
	page := storage.Listing{
		Folders: folders[min(offset, len(folders)):min(end, len(folders))],
		Keys:    files[max(0, offset-len(folders)):max(0, end-len(folders))],
		HasMore: end < total,
	}
	if page.HasMore {
		page.NextMarker = strconv.Itoa(end)
	}
	return page, nil
}

func (s *Server) readFolder(ctx context.Context, prefix string) (storage.Listing, error) {
	out := storage.Listing{Folders: []string{}}
	err := storage.WalkPages(ctx, s.store, prefix, func(page storage.Listing) error {
		for _, f := range page.Folders {
			if f != prefix && strings.HasPrefix(f, prefix) && strings.HasSuffix(f, "/") {
				out.Folders = append(out.Folders, f)
			}
		}
		for _, o := range page.Keys {
			if strings.HasPrefix(o.Key, prefix) && !strings.HasSuffix(o.Key, "/") && s.cfg.Supports(o.Key) {
				out.Keys = append(out.Keys, o)
			}
		}
		if len(out.Folders)+len(out.Keys) > 20000 {
			return errors.New("Cloud folder exceeds 20000 files or folders; narrow the folder")
		}
		return nil
	})
	if err != nil {
		return storage.Listing{}, err
	}
	sort.Slice(out.Keys, func(i, j int) bool {
		a, b := out.Keys[i], out.Keys[j]
		if a.Modified == b.Modified {
			return a.Key < b.Key
		}
		return a.Modified > b.Modified
	})
	return out, nil
}
