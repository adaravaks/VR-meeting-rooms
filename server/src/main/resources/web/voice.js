// Голосовая связь: WebRTC «каждый с каждым» (до 8 участников) и пространственный звук Web Audio.
// Сервер только пересылает сообщения установления связи; звук идёт напрямую между браузерами.

const SPEAK_LEVEL = 0.015;           // порог среднеквадратичного уровня «говорит»
const SPEAK_HOLD_MS = 400;           // индикатор не гаснет в коротких паузах между слогами

export class Voice {
  constructor(myId, sendSignal) {
    this.myId = myId;
    this.sendSignal = sendSignal;     // (to, data) => Promise
    this.peers = new Map();           // userId -> { pc, panner, analyser, audio, level }
    this.ctx = null;
    this.local = null;
    this.localAnalyser = null;
    this.talking = false;
  }

  /** Запуск после действия пользователя: браузер разрешает звук и микрофон только так. */
  async start() {
    this.ctx = new AudioContext();
    await this.ctx.resume();
    try {
      this.local = await navigator.mediaDevices.getUserMedia({
        audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
      });
    } catch (e) {
      this.local = null;              // без микрофона можно слушать, но не говорить
      throw new Error('микрофон недоступен: ' + e.message);
    } finally {
      if (this.local) {
        this.local.getAudioTracks().forEach((t) => { t.enabled = false; });
        const src = this.ctx.createMediaStreamSource(this.local);
        this.localAnalyser = this.ctx.createAnalyser();
        this.localAnalyser.fftSize = 512;
        src.connect(this.localAnalyser);
      }
    }
  }

  /** Нажатая клавиша «говорить»: микрофон включается только на время удержания. */
  setTalking(on) {
    this.talking = on;
    if (this.local) this.local.getAudioTracks().forEach((t) => { t.enabled = on; });
  }

  /** Привести набор соединений к списку участников в сети. */
  sync(onlineIds) {
    for (const id of onlineIds) {
      if (id !== this.myId && !this.peers.has(id) && this.myId < id) {
        this.call(id).catch(() => this.drop(id));     // собеседник ещё не открыл поток событий
      }
    }
    for (const id of [...this.peers.keys()]) {
      if (!onlineIds.includes(id)) this.drop(id);
    }
  }

  peer(id) {
    let p = this.peers.get(id);
    if (p) return p;
    const pc = new RTCPeerConnection({ iceServers: [] });
    p = { pc, panner: null, analyser: null, audio: null, level: 0, pending: [] };
    this.peers.set(id, p);
    if (this.local) this.local.getTracks().forEach((t) => pc.addTrack(t, this.local));
    else pc.addTransceiver('audio', { direction: 'recvonly' });
    pc.onicecandidate = (e) => { if (e.candidate) this.sendSignal(id, { candidate: e.candidate.toJSON() }); };
    pc.ontrack = (e) => this.attach(p, e.streams[0] || new MediaStream([e.track]));
    pc.onconnectionstatechange = () => { if (pc.connectionState === 'failed') this.drop(id); };
    return p;
  }

  attach(p, stream) {
    // Chrome отдаёт звук удалённого потока в Web Audio, только если поток подключён к элементу audio.
    p.audio = new Audio();
    p.audio.muted = true;
    p.audio.srcObject = stream;
    p.audio.play().catch(() => {});
    const src = this.ctx.createMediaStreamSource(stream);
    p.analyser = this.ctx.createAnalyser();
    p.analyser.fftSize = 512;
    p.panner = new PannerNode(this.ctx, {
      panningModel: 'HRTF', distanceModel: 'inverse', refDistance: 1, maxDistance: 20, rolloffFactor: 1.2,
    });
    src.connect(p.analyser);
    src.connect(p.panner).connect(this.ctx.destination);
  }

  async call(id) {
    const p = this.peer(id);
    const offer = await p.pc.createOffer();
    await p.pc.setLocalDescription(offer);
    await this.sendSignal(id, { sdp: p.pc.localDescription.toJSON() });
  }

  async onSignal(from, data) {
    const p = this.peer(from);
    if (data.sdp) {
      await p.pc.setRemoteDescription(data.sdp);
      for (const c of p.pending.splice(0)) await p.pc.addIceCandidate(c);
      if (data.sdp.type === 'offer') {
        await p.pc.setLocalDescription(await p.pc.createAnswer());
        await this.sendSignal(from, { sdp: p.pc.localDescription.toJSON() });
      }
    } else if (data.candidate) {
      if (p.pc.remoteDescription) await p.pc.addIceCandidate(data.candidate);
      else p.pending.push(data.candidate);
    }
  }

  drop(id) {
    const p = this.peers.get(id);
    if (!p) return;
    p.pc.close();
    if (p.audio) p.audio.srcObject = null;
    if (p.panner) p.panner.disconnect();
    this.peers.delete(id);
  }

  /** Положение источника звука — голова аватара собеседника. */
  placePeer(id, pos) {
    const p = this.peers.get(id);
    if (!p || !p.panner) return;
    const t = this.ctx.currentTime;
    p.panner.positionX.setValueAtTime(pos.x, t);
    p.panner.positionY.setValueAtTime(pos.y, t);
    p.panner.positionZ.setValueAtTime(pos.z, t);
  }

  /** Положение и направление слушателя — камера участника. */
  placeListener(pos, forward, up) {
    if (!this.ctx) return;
    const l = this.ctx.listener;
    const t = this.ctx.currentTime;
    l.positionX.setValueAtTime(pos.x, t); l.positionY.setValueAtTime(pos.y, t); l.positionZ.setValueAtTime(pos.z, t);
    l.forwardX.setValueAtTime(forward.x, t); l.forwardY.setValueAtTime(forward.y, t); l.forwardZ.setValueAtTime(forward.z, t);
    l.upX.setValueAtTime(up.x, t); l.upY.setValueAtTime(up.y, t); l.upZ.setValueAtTime(up.z, t);
  }

  static rms(analyser) {
    if (!analyser) return 0;
    const buf = new Float32Array(analyser.fftSize);
    analyser.getFloatTimeDomainData(buf);
    let sum = 0;
    for (const v of buf) sum += v * v;
    return Math.sqrt(sum / buf.length);
  }

  /** Кто сейчас говорит — по уровню принятого звука. */
  speakingIds() {
    const result = [];
    for (const [id, p] of this.peers) {
      p.level = Voice.rms(p.analyser);
      if (p.level > SPEAK_LEVEL) p.loudAt = performance.now();
      if (p.loudAt && performance.now() - p.loudAt < SPEAK_HOLD_MS) result.push(id);
    }
    return result;
  }

  selfSpeaking() {
    if (this.talking && Voice.rms(this.localAnalyser) > SPEAK_LEVEL) this.loudAt = performance.now();
    return this.talking && !!this.loudAt && performance.now() - this.loudAt < SPEAK_HOLD_MS;
  }

  stats() {
    return [...this.peers].map(([id, p]) => ({
      id, state: p.pc.connectionState, level: p.level, spatial: !!p.panner,
    }));
  }
}
