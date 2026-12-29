import {
  forwardRef,
  useEffect,
  useImperativeHandle,
  useRef,
  useState,
} from "react";
import { Camera, Check, ImagePlus, LoaderCircle, Trash2, Upload, X } from "lucide-react";

const MAX_BYTES = 5 * 1024 * 1024;
const ALLOWED_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);

const ImageUpload = forwardRef(function ImageUpload({
  label,
  description,
  value,
  currentImages = [],
  multiple = false,
  maxItems = 10,
  autoUpload = false,
  compact = false,
  context,
  onUpload,
  onUploaded,
  onRemove,
}, ref) {
  const inputRef = useRef(null);
  const [selectedFile, setSelectedFile] = useState(null);
  const [previewUrl, setPreviewUrl] = useState("");
  const [dragging, setDragging] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [progress, setProgress] = useState(0);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");

  useEffect(() => {
    if (!selectedFile) {
      setPreviewUrl("");
      return undefined;
    }
    const url = URL.createObjectURL(selectedFile);
    setPreviewUrl(url);
    return () => URL.revokeObjectURL(url);
  }, [selectedFile]);

  const validateFile = (file) => {
    if (!ALLOWED_TYPES.has(file.type)) {
      throw new Error("Choose a JPEG, PNG, or WebP image.");
    }
    if (file.size > MAX_BYTES) {
      throw new Error("Image must be 5 MB or smaller.");
    }
  };

  const uploadFile = async (file, uploadContext = context) => {
    setUploading(true);
    setProgress(0);
    setError("");
    setSuccess("");
    try {
      const response = await onUpload(file, (event) => {
        if (event.total) setProgress(Math.round((event.loaded / event.total) * 100));
      }, uploadContext);
      onUploaded?.(response.data);
      setSelectedFile(null);
      setProgress(100);
      if (compact) setSuccess("Image updated.");
      return response;
    } catch (uploadError) {
      setError(uploadError.response?.data?.message || "Image upload failed. Please try again.");
      throw uploadError;
    } finally {
      setUploading(false);
    }
  };

  const handleFiles = async (files) => {
    const candidates = Array.from(files || []);
    if (!candidates.length) return;
    setError("");
    setSuccess("");
    try {
      candidates.forEach(validateFile);
      if (multiple && currentImages.length + candidates.length > maxItems) {
        throw new Error(`A farm can have at most ${maxItems} gallery images.`);
      }
      if (multiple) {
        if (autoUpload) {
          for (const file of candidates) await uploadFile(file);
        }
      } else {
        setSelectedFile(candidates[0]);
        if (autoUpload && !compact) await uploadFile(candidates[0]);
      }
    } catch (validationError) {
      setError(validationError.response?.data?.message || validationError.message);
    }
  };

  useImperativeHandle(ref, () => ({
    uploadSelectedFile: async (uploadContext) => {
      if (!selectedFile) return null;
      return uploadFile(selectedFile, uploadContext);
    },
    clear: () => setSelectedFile(null),
  }));

  const removeCurrent = async (imageId) => {
    setError("");
    try {
      await onRemove?.(imageId);
    } catch (removeError) {
      setError(removeError.response?.data?.message || "Couldn’t remove this image.");
    }
  };

  const saveSelected = async () => {
    if (!selectedFile || uploading) return;
    try {
      await uploadFile(selectedFile);
    } catch {
      setSelectedFile(null);
    }
  };

  const cancelSelected = () => {
    setSelectedFile(null);
    setError("");
    setSuccess("");
  };

  if (compact) {
    return (
      <div className="image-upload image-upload-compact">
        <div className="image-upload-compact-frame">
          {previewUrl || value ? (
            <img src={previewUrl || value} alt="Product image" />
          ) : (
            <span className="image-upload-placeholder"><ImagePlus size={22} /></span>
          )}
          <button
            type="button"
            className="image-upload-camera"
            aria-label="Change product image"
            disabled={uploading}
            onClick={() => inputRef.current?.click()}
          >
            <Camera size={15} />
          </button>
          {uploading && (
            <span className="image-upload-loading" aria-label="Uploading image">
              <LoaderCircle size={18} />
            </span>
          )}
          <input
            ref={inputRef}
            type="file"
            accept="image/jpeg,image/png,image/webp"
            onChange={(event) => {
              handleFiles(event.target.files);
              event.target.value = "";
            }}
          />
        </div>
        {previewUrl && (
          <div className="image-upload-compact-actions">
            <button type="button" disabled={uploading} onClick={saveSelected}>
              <Check size={13} /> Save
            </button>
            <button type="button" disabled={uploading} onClick={cancelSelected}>
              <X size={13} /> Cancel
            </button>
          </div>
        )}
        {error && <p className="image-upload-error">{error}</p>}
        {success && <p className="image-upload-success">{success}</p>}
      </div>
    );
  }

  return (
    <div className="image-upload">
      <span className="image-upload-label">{label}</span>
      {description && <small className="image-upload-description">{description}</small>}
      {currentImages.length > 0 && (
        <div className="image-upload-grid">
          {currentImages.map((image) => (
            <article className="image-upload-preview" key={image.id}>
              <img src={image.url} alt="" loading="lazy" />
              <button type="button" onClick={() => removeCurrent(image.id)} aria-label="Remove image">
                <Trash2 size={14} />
              </button>
            </article>
          ))}
        </div>
      )}
      {!multiple && value && !selectedFile && (
        <div className="image-upload-preview image-upload-current">
          <img src={value} alt={`${label} preview`} />
          <button type="button" onClick={() => removeCurrent()} aria-label={`Remove ${label}`}>
            <Trash2 size={14} />
          </button>
        </div>
      )}
      {previewUrl && (
        <div className="image-upload-preview image-upload-current">
          <img src={previewUrl} alt="Selected image preview" />
          <button type="button" onClick={() => setSelectedFile(null)} aria-label="Clear selected image">
            <Trash2 size={14} />
          </button>
        </div>
      )}
      <div
        className={`image-upload-drop${dragging ? " is-dragging" : ""}`}
        onDragEnter={(event) => { event.preventDefault(); setDragging(true); }}
        onDragOver={(event) => event.preventDefault()}
        onDragLeave={() => setDragging(false)}
        onDrop={(event) => {
          event.preventDefault();
          setDragging(false);
          handleFiles(event.dataTransfer.files);
        }}
      >
        <ImagePlus size={22} />
        <span>{multiple ? "Drop gallery images here" : "Drop an image here"}</span>
        <small>JPEG, PNG or WebP · maximum 5 MB</small>
        <button type="button" className="text-button" onClick={() => inputRef.current?.click()}>
          <Upload size={14} /> Choose image
        </button>
        <input
          ref={inputRef}
          type="file"
          accept="image/jpeg,image/png,image/webp"
          multiple={multiple}
          onChange={(event) => handleFiles(event.target.files)}
        />
      </div>
      {!autoUpload && selectedFile && context != null && (
        <button
          type="button"
          className="button button-dark"
          disabled={uploading}
          onClick={() => uploadFile(selectedFile)}
        >
          {uploading ? `Uploading ${progress}%` : "Upload image"}
        </button>
      )}
      {uploading && <progress max="100" value={progress} />}
      {error && <p className="image-upload-error">{error}</p>}
    </div>
  );
});

export default ImageUpload;
