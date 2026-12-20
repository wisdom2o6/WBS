import { useEffect, useState, type ImgHTMLAttributes } from "react";
import { useAuth } from "../context/AuthContext";
import { fetchFileBlob, isProtectedUpload } from "../utils/protectedFiles";

type Props = Omit<ImgHTMLAttributes<HTMLImageElement>, "src"> & { src: string };

export function ProtectedImage({ src, ...props }: Props) {
  const { token } = useAuth();
  const [resolved, setResolved] = useState<{ source: string; url: string; token: string }>();

  useEffect(() => {
    let active = true;
    let objectUrl: string | undefined;
    if (!isProtectedUpload(src) || !token) return () => { active = false; };

    void fetchFileBlob(src, token)
      .then((blob) => {
        if (!active) return;
        objectUrl = URL.createObjectURL(blob);
        setResolved({ source: objectUrl, url: src, token });
      })
      .catch(() => undefined);

    return () => {
      active = false;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [src, token]);

  const protectedSource = isProtectedUpload(src);
  const currentObjectUrl =
    resolved?.url === src && resolved.token === token ? resolved.source : undefined;
  return <img {...props} src={protectedSource ? currentObjectUrl : src} />;
}
