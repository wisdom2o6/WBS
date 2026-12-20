import api from "../utils/api";
import type { User } from "../context/AuthContext";

export interface UserProfile extends User {
  userId: string;
  hasPassword: boolean;
}

export const profileService = {
  get: async () => (await api.get<UserProfile>("/users/me")).data,
  update: async (fullName: string) =>
    (await api.patch<UserProfile>("/users/me", { fullName })).data,
  uploadAvatar: async (file: File) => {
    const form = new FormData();
    form.append("file", file);
    return (
      await api.post<UserProfile>("/users/me/avatar", form, {
        headers: { "Content-Type": "multipart/form-data" },
      })
    ).data;
  },
  deleteAvatar: async () => (await api.delete<UserProfile>("/users/me/avatar")).data,
  changePassword: async (currentPassword: string, newPassword: string) =>
    api.put("/users/me/password", { currentPassword, newPassword }),
};
