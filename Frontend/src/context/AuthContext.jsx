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
  const [mockRole, setMockRole] = useState("client");

  // В api-режиме роль приходит из /api/me (нормализуем к нижнему регистру),
  // в mock-режиме берётся из тестового переключателя.
  const role = isApi ? (user?.role ? user.role.toLowerCase() : null) : mockRole;

  // Общая очистка сессии: токен и пользователь. Используется при выходе
  // и при 401 защищённого запроса. Вызывается только стабильными функциями,
  // поэтому безопасна в замыкании обработчика.
  const clearSession = useCallback(() => {
    clearToken();
    setUser(null);
    setStatus("anonymous");
  }, []);

  async function restore() {
    if (isMock) {
      setStatus("authenticated");
      return;
    }
    const token = getToken();
    if (!token) {
      setStatus("anonymous");
      return;
    }
    try {
      setUser(await getMe());
      setStatus("authenticated");
    } catch {
      clearSession();
    }
  }

  async function login(username, password) {
    const { accessToken } = await apiLogin(username, password);
    setToken(accessToken);
    try {
      setUser(await getMe());
      setStatus("authenticated");
    } catch (failure) {
      clearToken();
      throw failure;
    }
  }

  function logout() {
    clearSession();
  }

  useEffect(() => {
    restore();
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(clearSession);
    return () => setUnauthorizedHandler(null);
  }, [clearSession]);

  return (
    <AuthContext.Provider value={{ user, status, role, login, logout, setMockRole }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) throw new Error("useAuth используется внутри AuthProvider");
  return context;
}
