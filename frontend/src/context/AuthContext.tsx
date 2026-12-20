import React, { createContext, useCallback, useContext, useState } from "react";

export interface User {
  userId?: string;
  id?: string;
  username: string;
  email: string;
  fullName?: string;
  avatarUrl?: string;
  authProvider?: "LOCAL" | "GOOGLE" | "LOCAL_GOOGLE" | "LEGACY";
}

interface AuthContextType {
  user: User | null;
  token: string | null;
  login: (token: string, user: User, remember?: boolean) => void;
  updateUser: (user: User) => void;
  logout: () => void;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({
  children,
}) => {
  const [user, setUser] = useState<User | null>(() => {
    const savedUser =
      localStorage.getItem("userInfo") || sessionStorage.getItem("userInfo");
    const savedToken =
      localStorage.getItem("accessToken") ||
      sessionStorage.getItem("accessToken");
    try {
      return savedUser && savedToken ? JSON.parse(savedUser) : null;
    } catch {
      return null;
    }
  });
  const [token, setToken] = useState<string | null>(
    localStorage.getItem("accessToken") ||
      sessionStorage.getItem("accessToken"),
  );

  const login = (newToken: string, userData: User, remember = true) => {
    localStorage.removeItem("accessToken");
    localStorage.removeItem("userInfo");
    sessionStorage.removeItem("accessToken");
    sessionStorage.removeItem("userInfo");
    const storage = remember ? localStorage : sessionStorage;
    storage.setItem("accessToken", newToken);
    storage.setItem("userInfo", JSON.stringify(userData));
    setToken(newToken);
    setUser(userData);
  };

  const logout = () => {
    localStorage.removeItem("accessToken");
    localStorage.removeItem("userInfo");
    sessionStorage.removeItem("accessToken");
    sessionStorage.removeItem("userInfo");
    setToken(null);
    setUser(null);
  };

  const updateUser = useCallback((userData: User) => {
    const savedToken =
      localStorage.getItem("accessToken") ||
      sessionStorage.getItem("accessToken");
    const storage = localStorage.getItem("accessToken")
      ? localStorage
      : sessionStorage;
    if (savedToken) storage.setItem("userInfo", JSON.stringify(userData));
    setUser(userData);
  }, []);

  return (
    <AuthContext.Provider value={{ user, token, login, updateUser, logout }}>
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) throw new Error("useAuth must be used within AuthProvider");
  return context;
};
