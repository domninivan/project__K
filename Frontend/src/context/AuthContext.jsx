import { createContext, useCallback, useContext, useEffect, useState } from "react";
import { isApi, isMock } from "../config/dataMode";
import { login as apiLogin, getMe } from "../api/authApi";
import {
  getToken,
  setToken,
  clearToken,
  setUnauthorizedHandler,
} from "../api/httpClient";

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [status, setStatus] = useState("loading");
  const [sessionError, setSessionError] = useState(null);
  const [mockRole, setMockRole] = useState("manager");

  // В api-режиме роль приходит из /api/me (нормализуем к нижнему регистру),
  // в mock-режиме берётся из тестового переключателя.
  const role = isApi ? (user?.role ? String(user.role).toLowerCase() : null) : mockRole;

  // Общая очистка сессии: токен и пользователь. Используется при выходе
  // и при 401 защищённого запроса. Вызывается только стабильными функциями,
  // поэтому безопасна в замыкании обработчика.
  const clearSession = useCallback(() => {
    clearToken();
    setUser(null);
    setSessionError(null);
    setStatus("anonymous");
  }, []);

  const restore = useCallback(async () => {
    if (isMock) {
      setSessionError(null);
      setStatus("authenticated");
      return;
    }

    const token = getToken();
    if (!token) {
      setUser(null);
      setSessionError(null);
      setStatus("anonymous");
      return;
    }

    setStatus("loading");
    setSessionError(null);
    try {
      setUser(await getMe());
      setStatus("authenticated");
    } catch (failure) {
      // 401 означает, что сессия больше не действует. Сетевую ошибку нельзя
      // трактовать как выход: токен сохраняется, пользователь может повторить.
      if (failure.status === 401) {
        clearSession();
        return;
      }
      setStatus("unavailable");
      setSessionError(failure.message || "Сервер недоступен.");
    }
  }, [clearSession]);

  async function login(username, password) {
    const { accessToken } = await apiLogin(username, password);
    setToken(accessToken);
    try {
      setUser(await getMe());
      setSessionError(null);
      setStatus("authenticated");
    } catch (failure) {
      clearToken();
      setUser(null);
      setSessionError(null);
      setStatus("anonymous");
      throw failure;
    }
  }

  function logout() {
    clearSession();
  }

  useEffect(() => {
    restore();
  }, [restore]);

  useEffect(() => {
    setUnauthorizedHandler(clearSession);
    return () => setUnauthorizedHandler(null);
  }, [clearSession]);

  return (
    <AuthContext.Provider
      value={{
        user,
        status,
        role,
        sessionError,
        login,
        logout,
        retrySession: restore,
        setMockRole,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) throw new Error("useAuth используется внутри AuthProvider");
  return context;
}
