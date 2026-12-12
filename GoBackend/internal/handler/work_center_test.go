package handler_test

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/domninivan/project__K/GoBackend/internal/handler"
	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/router"
	"github.com/gin-gonic/gin"
	"github.com/google/go-cmp/cmp"
)

type fakeWorkCenterService struct {
	listResp    []model.WorkCenter
	listErr     error
	createResp  *model.WorkCenter
	createErr   error
	getResp     *model.WorkCenter
	getErr      error
	updateResp  *model.WorkCenter
	updateErr   error
	archiveResp *model.WorkCenter
	archiveErr  error
}

func (f *fakeWorkCenterService) List(ctx context.Context) ([]model.WorkCenter, error) {
	return f.listResp, f.listErr
}

func (f *fakeWorkCenterService) Get(ctx context.Context, id int64) (*model.WorkCenter, error) {
	return f.getResp, f.getErr
}

func (f *fakeWorkCenterService) Create(ctx context.Context, req model.CreateWorkCenterRequest) (*model.WorkCenter, error) {
	return f.createResp, f.createErr
}

func (f *fakeWorkCenterService) Update(ctx context.Context, id int64, req model.UpdateWorkCenterRequest) (*model.WorkCenter, error) {
	return f.updateResp, f.updateErr
}

func (f *fakeWorkCenterService) Archive(ctx context.Context, id int64, req model.ArchiveWorkCenterRequest) (*model.WorkCenter, error) {
	return f.archiveResp, f.archiveErr
}

type fakeHealth struct{ err error }

func (f *fakeHealth) Check(ctx context.Context) error { return f.err }

func newTestRouter(svc *fakeWorkCenterService) *gin.Engine {
	gin.SetMode(gin.TestMode)
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	return router.New(router.Handlers{
		Health:     handler.NewHealth(&fakeHealth{}, log),
		WorkCenter: handler.NewWorkCenter(svc, nil, log),
	}, log)
}

func doJSON(t *testing.T, r *gin.Engine, method, target, body string, hdr map[string]string) *httptest.ResponseRecorder {
	t.Helper()
	req := httptest.NewRequest(method, target, strings.NewReader(body))
	req.Header.Set("Content-Type", "application/json")
	for k, v := range hdr {
		req.Header.Set(k, v)
	}
	w := httptest.NewRecorder()
	r.ServeHTTP(w, req)
	return w
}

func TestCreateWorkCenter(t *testing.T) {
	tests := []struct {
		name       string
		body       string
		svcResp    *model.WorkCenter
		svcErr     error
		wantStatus int
		want       *model.WorkCenter
	}{
		{
			name:       "created",
			body:       `{"code":"WC-01","title":"Press","active":false,"operationTypes":["OT-1","OT-2"]}`,
			svcResp:    &model.WorkCenter{ID: 1, Code: "WC-01", Title: "Press", Active: false, OperationTypes: []string{"OT-1", "OT-2"}},
			want:       &model.WorkCenter{ID: 1, Code: "WC-01", Title: "Press", Active: false, OperationTypes: []string{"OT-1", "OT-2"}},
			wantStatus: http.StatusCreated,
		},
		{
			name:       "malformed json",
			body:       `{"code":`,
			wantStatus: http.StatusBadRequest,
		},
		{
			name:       "validation: empty code",
			body:       `{"code":"","title":"Press","operationTypes":["OT-1"]}`,
			wantStatus: http.StatusBadRequest,
		},
		{
			name:       "conflict",
			body:       `{"code":"WC-01","title":"Press","operationTypes":["OT-1"]}`,
			svcErr:     fmt.Errorf("insert work_center: %w", model.ErrConflict),
			wantStatus: http.StatusConflict,
		},
		{
			name:       "internal error",
			body:       `{"code":"WC-01","title":"Press","operationTypes":["OT-1"]}`,
			svcErr:     errors.New("db down"),
			wantStatus: http.StatusInternalServerError,
		},
	}

	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			t.Parallel()
			svc := &fakeWorkCenterService{createResp: tc.svcResp, createErr: tc.svcErr}
			w := doJSON(t, newTestRouter(svc), http.MethodPost, "/api/work-centers", tc.body, nil)

			if w.Code != tc.wantStatus {
				t.Fatalf("status = %d, want %d (body: %s)", w.Code, tc.wantStatus, w.Body)
			}

			if tc.want != nil {
				var got model.WorkCenter
				if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
					t.Fatalf("unmarshal %s: %v", w.Body, err)
				}
				if diff := cmp.Diff(tc.want, &got); diff != "" {
					t.Errorf("response mismatch (-want +got):\n%s", diff)
				}
				return
			}

			var resp map[string]any
			if err := json.Unmarshal(w.Body.Bytes(), &resp); err != nil {
				t.Fatalf("unmarshal %s: %v", w.Body, err)
			}
			if _, ok := resp["error"]; !ok {
				t.Errorf("no \"error\" key in %s", w.Body)
			}
		})
	}
}

func TestListWorkCenters(t *testing.T) {
	t.Parallel()

	tests := []struct {
		name       string
		svcResp    []model.WorkCenter
		svcErr     error
		wantStatus int
		want       []model.WorkCenter
	}{
		{
			name: "ok",
			svcResp: []model.WorkCenter{
				{ID: 1, Code: "WC-01", Title: "Press", Active: true, OperationTypes: []string{"OT-1", "OT-2"}},
			},
			want: []model.WorkCenter{
				{ID: 1, Code: "WC-01", Title: "Press", Active: true, OperationTypes: []string{"OT-1", "OT-2"}},
			},
			wantStatus: http.StatusOK,
		},
		{
			name:       "internal error",
			svcErr:     errors.New("db down"),
			wantStatus: http.StatusInternalServerError,
		},
	}

	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			t.Parallel()
			svc := &fakeWorkCenterService{listResp: tc.svcResp, listErr: tc.svcErr}
			w := doJSON(t, newTestRouter(svc), http.MethodGet, "/api/work-centers", "", nil)
			if w.Code != tc.wantStatus {
				t.Fatalf("status = %d, want %d (body: %s)", w.Code, tc.wantStatus, w.Body)
			}

			if tc.want != nil {
				var got []model.WorkCenter
				if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
					t.Fatalf("unmarshal %s: %v", w.Body, err)
				}
				if diff := cmp.Diff(tc.want, got); diff != "" {
					t.Errorf("response mismatch (-want +got):\n%s", diff)
				}
				return
			}

			var resp map[string]any
			if err := json.Unmarshal(w.Body.Bytes(), &resp); err != nil {
				t.Fatalf("unmarshal %s: %v", w.Body, err)
			}
			if _, ok := resp["error"]; !ok {
				t.Errorf("no \"error\" key in %s", w.Body)
			}

		})
	}

}

func TestRequestIDEcho(t *testing.T) {
	t.Parallel()

	svc := &fakeWorkCenterService{listResp: []model.WorkCenter{}}
	w := doJSON(t, newTestRouter(svc), http.MethodGet, "/api/work-centers", "", map[string]string{
		"X-Request-Id": "test-id-123",
	})

	if got := w.Header().Get("X-Request-Id"); got != "test-id-123" {
		t.Errorf("X-Request-Id = %q, want %q", got, "test-id-123")
	}

}

// ---------------------------------------------------------------------------
// Новые методы #59: ответ/ошибки в формате {code, message, ...}
// ---------------------------------------------------------------------------

func TestUpdateWorkCenter(t *testing.T) {
	t.Parallel()

	tests := []struct {
		name       string
		body       string
		svcResp    *model.WorkCenter
		svcErr     error
		wantStatus int
		wantCode   string
	}{
		{
			name:       "ok",
			body:       `{"code":"TURN-001","title":"Токарный №1 (обновлён)","operationTypes":["TURNING"],"expectedVersion":3}`,
			svcResp:    &model.WorkCenter{ID: 2, Code: "TURN-001", Title: "Токарный №1 (обновлён)", Active: true, Version: 4, OperationTypes: []string{"TURNING"}},
			wantStatus: http.StatusOK,
		},
		{
			name:       "version conflict -> 409 VERSION_CONFLICT",
			body:       `{"code":"TURN-001","title":"X","operationTypes":["TURNING"],"expectedVersion":2}`,
			svcErr:     fmt.Errorf("%w: wc 2 has version 3, expected 2", model.ErrVersionConflict),
			wantStatus: http.StatusConflict,
			wantCode:   "VERSION_CONFLICT",
		},
		{
			name:       "affected plans -> 409 with payload",
			body:       `{"code":"TURN-001","title":"X","operationTypes":[],"expectedVersion":3}`,
			svcErr:     &model.PlansAffectedError{Plans: []model.AffectedPlan{{PlanID: 12, OrderID: 5, Reason: "OPERATION_TYPE_REMOVED"}}},
			wantStatus: http.StatusConflict,
			wantCode:   "ACTIVE_PLANS_AFFECTED",
		},
		{
			name:       "not found -> 404",
			body:       `{"code":"X","title":"Y","operationTypes":["TURNING"],"expectedVersion":1}`,
			svcErr:     model.ErrNotFound,
			wantStatus: http.StatusNotFound,
			wantCode:   "NOT_FOUND",
		},
	}

	for _, tc := range tests {
		t.Run(tc.name, func(t *testing.T) {
			t.Parallel()
			svc := &fakeWorkCenterService{updateResp: tc.svcResp, updateErr: tc.svcErr}
			w := doJSON(t, newTestRouter(svc), http.MethodPut, "/api/work-centers/2", tc.body, nil)
			if w.Code != tc.wantStatus {
				t.Fatalf("status = %d, want %d (body: %s)", w.Code, tc.wantStatus, w.Body)
			}
			if tc.wantCode != "" {
				var resp map[string]any
				if err := json.Unmarshal(w.Body.Bytes(), &resp); err != nil {
					t.Fatalf("unmarshal %s: %v", w.Body, err)
				}
				if got, _ := resp["code"].(string); got != tc.wantCode {
					t.Errorf("code = %q, want %q (body: %s)", got, tc.wantCode, w.Body)
				}
			}
		})
	}
}

func TestArchiveWorkCenterAffectedPlansPayload(t *testing.T) {
	t.Parallel()

	svc := &fakeWorkCenterService{archiveErr: &model.PlansAffectedError{
		Plans: []model.AffectedPlan{{PlanID: 14, OrderID: 8, Reason: "WORK_CENTER_ARCHIVED"}},
	}}
	w := doJSON(t, newTestRouter(svc), http.MethodPost, "/api/work-centers/1/archive",
		`{"expectedVersion":3,"commandId":"11111111-1111-4111-8111-111111111111"}`, nil)

	if w.Code != http.StatusConflict {
		t.Fatalf("status = %d, want 409 (body: %s)", w.Code, w.Body)
	}
	var resp struct {
		Code          string               `json:"code"`
		AffectedPlans []model.AffectedPlan `json:"affectedPlans"`
	}
	if err := json.Unmarshal(w.Body.Bytes(), &resp); err != nil {
		t.Fatalf("unmarshal %s: %v", w.Body, err)
	}
	if resp.Code != "ACTIVE_PLANS_AFFECTED" || len(resp.AffectedPlans) != 1 || resp.AffectedPlans[0].Reason != "WORK_CENTER_ARCHIVED" {
		t.Errorf("unexpected payload: %+v", resp)
	}
}

func TestArchiveWorkCenterInvalidCommandId(t *testing.T) {
	t.Parallel()

	svc := &fakeWorkCenterService{archiveErr: model.ErrInvalidCommandId}
	w := doJSON(t, newTestRouter(svc), http.MethodPost, "/api/work-centers/1/archive",
		`{"expectedVersion":3,"commandId":"not-a-uuid"}`, nil)

	if w.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400 (body: %s)", w.Code, w.Body)
	}
	var resp map[string]any
	if err := json.Unmarshal(w.Body.Bytes(), &resp); err != nil {
		t.Fatalf("unmarshal %s: %v", w.Body, err)
	}
	if got, _ := resp["code"].(string); got != "INVALID_REQUEST" {
		t.Errorf("code = %q, want INVALID_REQUEST", got)
	}
}
