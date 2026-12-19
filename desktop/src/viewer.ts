import * as THREE from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";

export type DisplayMode = "solid" | "wireframe" | "points";

export interface ViewerStats {
  vertices: number;
  triangles: number;
  cameraDistance: string;
}

export class AeroScanViewer {
  private readonly container: HTMLElement;
  private readonly scene: THREE.Scene;
  private readonly camera: THREE.PerspectiveCamera;
  private readonly renderer: THREE.WebGLRenderer;
  private readonly controls: OrbitControls;
  private readonly gridHelper: THREE.GridHelper;
  private readonly axesHelper: THREE.AxesHelper;
  private readonly lightsGroup: THREE.Group;
  private readonly subjectGroup: THREE.Group;
  private readonly solidMesh: THREE.Mesh;
  private readonly wireOverlay: THREE.LineSegments;
  private readonly pointsCloud: THREE.Points;
  private readonly resizeObserver: ResizeObserver;
  private readonly onStats?: (stats: ViewerStats) => void;
  private rafId = 0;
  private disposed = false;
  private mode: DisplayMode = "solid";
  private lastHudUpdate = 0;

  constructor(container: HTMLElement, onStats?: (stats: ViewerStats) => void) {
    this.container = container;
    this.onStats = onStats;

    this.scene = new THREE.Scene();
    this.scene.background = new THREE.Color(0x0b0d10);
    this.scene.fog = new THREE.Fog(0x0b0d10, 14, 34);

    const width = Math.max(container.clientWidth, 1);
    const height = Math.max(container.clientHeight, 1);

    // Right-handed Y-up, -Z forward, metres (matches ARCore & AeroScan spec)
    this.camera = new THREE.PerspectiveCamera(45, width / height, 0.05, 100);
    this.camera.position.set(2.4, 1.8, 2.8);

    this.renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: "default" });
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    this.renderer.setSize(width, height);
    this.renderer.outputColorSpace = THREE.SRGBColorSpace;
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = 1.05;
    container.appendChild(this.renderer.domElement);

    this.controls = new OrbitControls(this.camera, this.renderer.domElement);
    this.controls.enableDamping = true;
    this.controls.dampingFactor = 0.08;
    this.controls.enablePan = true;
    this.controls.enableZoom = true;
    this.controls.minDistance = 0.35;
    this.controls.maxDistance = 24;
    this.controls.target.set(0, 0.45, 0);
    this.controls.update();

    // Lighting rig
    this.lightsGroup = new THREE.Group();
    const hemi = new THREE.HemisphereLight(0xcbe0ff, 0x1b2028, 0.9);
    const key = new THREE.DirectionalLight(0xffffff, 1.6);
    key.position.set(3.5, 5.2, 4.0);
    const rim = new THREE.DirectionalLight(0x4ea1ff, 0.75);
    rim.position.set(-4.0, 2.2, -3.5);
    this.lightsGroup.add(hemi, key, rim);
    this.scene.add(this.lightsGroup);

    // Metric ground grid (10m x 10m, 0.5m cell spacing)
    this.gridHelper = new THREE.GridHelper(10, 20, 0x3b4454, 0x1c2129);
    this.scene.add(this.gridHelper);

    // Coordinate axes (R=+X, G=+Y up, B=+Z)
    this.axesHelper = new THREE.AxesHelper(1.2);
    this.axesHelper.position.set(0, 0.002, 0);
    this.scene.add(this.axesHelper);

    // Calibration test object (0.9m tall pedestal + faceted geodesic target)
    this.subjectGroup = new THREE.Group();

    const sphereGeo = new THREE.IcosahedronGeometry(0.45, 2);
    const solidMat = new THREE.MeshStandardMaterial({
      color: 0x326fa8,
      roughness: 0.42,
      metalness: 0.18,
      flatShading: true,
    });
    this.solidMesh = new THREE.Mesh(sphereGeo, solidMat);
    this.solidMesh.position.set(0, 0.45, 0);

    const edgesGeo = new THREE.EdgesGeometry(sphereGeo, 1);
    const edgesMat = new THREE.LineBasicMaterial({
      color: 0x7ac0ff,
      transparent: true,
      opacity: 0.35,
    });
    this.wireOverlay = new THREE.LineSegments(edgesGeo, edgesMat);
    this.wireOverlay.position.copy(this.solidMesh.position);

    const pointsMat = new THREE.PointsMaterial({
      color: 0x60b4ff,
      size: 0.032,
      sizeAttenuation: true,
    });
    this.pointsCloud = new THREE.Points(sphereGeo, pointsMat);
    this.pointsCloud.position.copy(this.solidMesh.position);
    this.pointsCloud.visible = false;

    this.subjectGroup.add(this.solidMesh, this.wireOverlay, this.pointsCloud);
    this.scene.add(this.subjectGroup);

    this.resizeObserver = new ResizeObserver(() => this.handleResize());
    this.resizeObserver.observe(this.container);

    this.emitStats();
    this.animate(0);
  }

  public setDisplayMode(mode: DisplayMode): void {
    this.mode = mode;
    const solidMat = this.solidMesh.material as THREE.MeshStandardMaterial;
    const wireMat = this.wireOverlay.material as THREE.LineBasicMaterial;

    if (mode === "solid") {
      this.solidMesh.visible = true;
      solidMat.wireframe = false;
      this.wireOverlay.visible = true;
      wireMat.opacity = 0.25;
      this.pointsCloud.visible = false;
    } else if (mode === "wireframe") {
      this.solidMesh.visible = true;
      solidMat.wireframe = true;
      this.wireOverlay.visible = false;
      this.pointsCloud.visible = false;
    } else {
      this.solidMesh.visible = false;
      this.wireOverlay.visible = false;
      this.pointsCloud.visible = true;
    }
  }

  public setGridVisible(visible: boolean): void {
    this.gridHelper.visible = visible;
  }

  public setAxesVisible(visible: boolean): void {
    this.axesHelper.visible = visible;
  }

  public setLightsEnabled(enabled: boolean): void {
    this.lightsGroup.visible = enabled;
    const solidMat = this.solidMesh.material as THREE.MeshStandardMaterial;
    solidMat.emissive.setHex(enabled ? 0x000000 : 0x203a52);
    solidMat.emissiveIntensity = enabled ? 0 : 0.9;
  }

  public resetCamera(): void {
    this.camera.position.set(2.4, 1.8, 2.8);
    this.controls.target.set(0, 0.45, 0);
    this.controls.update();
    this.emitStats();
  }

  public getDisplayMode(): DisplayMode {
    return this.mode;
  }

  private handleResize(): void {
    if (this.disposed) return;
    const width = Math.max(this.container.clientWidth, 1);
    const height = Math.max(this.container.clientHeight, 1);
    this.camera.aspect = width / height;
    this.camera.updateProjectionMatrix();
    this.renderer.setSize(width, height);
  }

  private emitStats(): void {
    if (!this.onStats) return;
    const geo = this.solidMesh.geometry;
    const pos = geo.getAttribute("position");
    const vertices = pos ? pos.count : 0;
    const triangles = geo.index ? geo.index.count / 3 : Math.floor(vertices / 3);
    const dist = this.camera.position.distanceTo(this.controls.target);
    this.onStats({
      vertices,
      triangles,
      cameraDistance: `${dist.toFixed(2)} m`,
    });
  }

  private animate = (timestamp: number): void => {
    if (this.disposed) return;
    this.rafId = requestAnimationFrame(this.animate);
    this.controls.update();
    this.renderer.render(this.scene, this.camera);

    if (timestamp - this.lastHudUpdate > 250) {
      this.lastHudUpdate = timestamp;
      this.emitStats();
    }
  };

  public dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    cancelAnimationFrame(this.rafId);
    this.resizeObserver.disconnect();
    this.controls.dispose();

    const disposedGeos = new Set<THREE.BufferGeometry>();
    const disposedMats = new Set<THREE.Material>();

    this.scene.traverse((obj) => {
      const mesh = obj as THREE.Mesh | THREE.LineSegments | THREE.Points;
      if (mesh.geometry && !disposedGeos.has(mesh.geometry)) {
        disposedGeos.add(mesh.geometry);
        mesh.geometry.dispose();
      }
      if (mesh.material) {
        const mats = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
        for (const mat of mats) {
          if (!disposedMats.has(mat)) {
            disposedMats.add(mat);
            mat.dispose();
          }
        }
      }
    });

    this.renderer.dispose();
    if (this.renderer.domElement.parentNode === this.container) {
      this.container.removeChild(this.renderer.domElement);
    }
  }
}
