import { useEffect, useState, type ImgHTMLAttributes } from "react";
import { useAuth } from "../context/AuthContext";
import { fetchFileBlob, isProtectedUpload } from "../utils/protectedFiles";

type Props = Omit<ImgHTMLAttributes<HTMLImageElement>, "src"> & { src: string };

export function ProtectedImage({ src, ...props }: Props) {
  const { token } = useAuth();
  const [resolved, setResolved] = useState<{ source: string; url: string; token: string }>();
  const [missing, setMissing] = useState<{ url: string; token: string }>();

  useEffect(() => {
    let active = true;
    let objectUrl: string | undefined;
    if (!isProtectedUpload(src) || !token) return () => { active = false; };

    void fetchFileBlob(src, token)
      .then((blob) => {
        if (!active) return;
        setMissing(undefined);
        objectUrl = URL.createObjectURL(blob);
        setResolved({ source: objectUrl, url: src, token });
      })
      .catch(() => {
        if (!active) return;
        setMissing({ url: src, token });
      });

    return () => {
      active = false;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [src, token]);

  const protectedSource = isProtectedUpload(src);
  const isMissing = missing?.url === src && missing.token === token;
  if (isMissing) {
    return (
      <span
        className="message-edited"
        style={{
          display: "inline-flex",
          alignItems: "center",
          gap: 6,
          padding: "8px 12px",
          borderRadius: 8,
          background: "rgba(180, 71, 63, 0.08)",
          color: "#b4473f",
          fontStyle: "normal",
        }}
      >
        File không tồn tại
      </span>
    );
  }
  const currentObjectUrl =
    resolved?.url === src && resolved.token === token ? resolved.source : undefined;
  return <img {...props} src={protectedSource ? currentObjectUrl : src} />;
}
