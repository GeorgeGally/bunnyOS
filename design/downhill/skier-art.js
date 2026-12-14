// Source art for the Downhill skier. Columns run from hard left to hard right;
// rows sample a complete glide cycle. The boots share one registration point.
export function renderSkierAtlas(T) {
  const tile=128, directions=7, phases=8;
  const atlas=document.createElement('canvas');
  atlas.width=tile*directions;atlas.height=tile*phases;
  const ctx=atlas.getContext('2d');ctx.imageSmoothingQuality='high';
  const renderer=new T.WebGLRenderer({alpha:true,antialias:true,preserveDrawingBuffer:true});
  renderer.setSize(tile*2,tile*2,false);renderer.setClearColor(0,0);
  const scene=new T.Scene(),camera=new T.OrthographicCamera(-1.07,1.07,1.07,-1.07,.01,20);
  camera.position.set(0,2.12,4.5);camera.lookAt(0,.78,0);
  scene.add(new T.HemisphereLight(0xfff8e6,0xbca391,1.48));
  for(const [x,y,z,power,color] of [[-3,5,4,2.55,0xfff1d2],[3,3,-2,1.1,0xffece3],[1,1,3,.35,0xcceaf1]]){
    const light=new T.DirectionalLight(color,power);light.position.set(x,y,z);scene.add(light);
  }
  const material=(c,roughness=.56)=>new T.MeshStandardMaterial({color:c,roughness});
  const m={
    cream:material('#edd9b9'),face:material('#d5ae86'),pom:material('#e57856'),
    rim:material('#51564e',.3),lens:material('#283f43',.18),shine:material('#d1e0cd',.26),
    jacket:material('#e49332'),hem:material('#cb7927'),scarf:material('#c6543f'),
    cuff:material('#cb7840'),glove:material('#e7c5a2'),pants:material('#355660'),
    boot:material('#456167'),sole:material('#263c46'),ski:material('#6fc7de',.32),
    stripe:material('#c2eced',.3),pole:material('#668b93',.34),steel:material('#a3b8b8',.3)
  };
  const vec=(x,y,z)=>new T.Vector3(x,y,z);
  function group(parent){const g=new T.Group();parent.add(g);return g;}
  function mesh(parent,geo,mat){const o=new T.Mesh(geo,mat);parent.add(o);return o;}
  const ball=new T.SphereGeometry(1,32,24);
  function oval(parent,center,scale,mat){
    const o=mesh(parent,ball,mat);o.position.copy(center);o.scale.set(...scale);return o;
  }
  function bone(parent,r1,r2,mat){
    return mesh(parent,new T.CylinderGeometry(r2,r1,1,16),mat);
  }
  const up=vec(0,1,0);
  function between(o,a,b){
    const delta=b.clone().sub(a);o.position.copy(a).lerp(b,.5);o.scale.y=delta.length();
    o.quaternion.setFromUnitVectors(up,delta.normalize());
  }
  function curve(parent,pts,r,mat){
    return mesh(parent,new T.TubeGeometry(new T.CatmullRomCurve3(pts),22,r,8,false),mat);
  }
  const root=group(scene),hips=group(root),head=group(hips);
  head.position.set(0,1.08,.025);
  oval(head,vec(0,-.07,.025),[.295,.264,.269],m.face);
  oval(head,vec(0,.077,-.009),[.36,.341,.322],m.cream);
  oval(head,vec(0,.417,-.045),[.086,.085,.085],m.pom);
  const band=mesh(head,new T.TorusGeometry(.318,.032,12,68),m.rim);
  band.rotation.x=Math.PI/2;band.scale.set(1.09,.96,1);band.position.y=.015;
  // A visor wrapped around the face keeps its profile visible in a deep carve.
  function visor(width,height,depth,mat){
    const verts=[],ind=[];
    for(let i=0;i<=36;i++){
      const t=i/36,angle=(t-.5)*1.97,x=width*Math.sin(angle),z=depth*Math.cos(angle);
      const round=Math.pow(Math.max(0,Math.sin(Math.PI*t)),.30);
      for(let j=0;j<=6;j++){
        const v=j/6;verts.push(x,.018+(v-.5)*height*round,z+.019*Math.sin(Math.PI*v)*round);
        if(i<36&&j<6){const k=i*7+j;ind.push(k,k+7,k+1,k+1,k+7,k+8);}
      }
    }
    const g=new T.BufferGeometry();g.setAttribute('position',new T.Float32BufferAttribute(verts,3));g.setIndex(ind);g.computeVertexNormals();mat.side=T.DoubleSide;mesh(head,g,mat);
  }
  visor(.365,.184,.334,m.rim);visor(.342,.134,.351,m.lens);
  for(const side of [-1,1]){
    const pts=[];
    for(let j=0;j<=8;j++){
      const x=side*.116+(j/8-.5)*.094;
      pts.push(vec(x,.002+.037*Math.sin(Math.PI*j/8),.352*Math.sqrt(1-(x/.342)**2)+.019));
    }
    curve(head,pts,.011,m.shine);
  }
  const jacket=mesh(hips,new T.LatheGeometry([[.06,.408],[.18,.419],[.218,.45],[.221,.53],[.195,.681],[.149,.759],[.085,.787]]
    .map(([x,y])=>new T.Vector2(x,y)),48),m.jacket);jacket.scale.z=.86;
  oval(hips,vec(0,.766,0),[.166,.073,.145],m.scarf);
  const knot=oval(hips,vec(.128,.751,-.042),[.076,.072,.070],m.pom);
  const scarf=group(hips);scarf.position.copy(knot.position);
  function scarfTail(base,size){
    const pts=[],indices=[];
    for(let j=0;j<=16;j++){
      const t=j/16;for(const edge of [-1,1])pts.push(.23*t*size,base+.055*Math.sin(t*3.7)+edge*(.039+.008*t),-.27*t);
      if(j<16){const k=2*j;indices.push(k,k+1,k+2,k+1,k+3,k+2);}
    }
    const geo=new T.BufferGeometry();geo.setAttribute('position',new T.Float32BufferAttribute(pts,3));geo.setIndex(indices);geo.computeVertexNormals();
    m.scarf.side=T.DoubleSide;return mesh(scarf,geo,m.scarf);
  }
  scarfTail(0,1.1);const shortTail=scarfTail(-.025,.69);shortTail.rotation.z=-.30;
  function skiBlade(parent){
    const outline=new T.Shape();outline.moveTo(-.035,-.45);outline.quadraticCurveTo(-.070,-.435,-.068,-.395);
    outline.quadraticCurveTo(-.049,0,-.074,.43);outline.quadraticCurveTo(-.075,.58,0,.622);
    outline.quadraticCurveTo(.075,.58,.074,.43);outline.quadraticCurveTo(.049,0,.068,-.395);
    outline.quadraticCurveTo(.070,-.435,.035,-.45);outline.closePath();
    const geo=new T.ExtrudeGeometry(outline,{depth:.016,bevelEnabled:true,bevelSize:.007,bevelThickness:.006,bevelSegments:2,curveSegments:12});
    geo.rotateX(Math.PI/2);const p=geo.attributes.position;
    for(let i=0;i<p.count;i++){const z=p.getZ(i);p.setY(i,p.getY(i)+.105*Math.pow(Math.max(0,(z-.38)/.242),2));}
    geo.computeVertexNormals();mesh(parent,geo,m.ski);
    curve(parent,[vec(0,.006,.26),vec(0,.012,.36),vec(0,.035,.49)],.007,m.stripe);
  }
  const arms=[],legs=[];
  for(const side of [-1,1]){
    const ski=group(root);skiBlade(ski);
    oval(ski,vec(0,.071,.039),[.082,.068,.134],m.sole);
    oval(ski,vec(0,.13,.011),[.077,.09,.106],m.boot);
    const leg={side,ski,thigh:bone(root,.084,.072,m.pants),shin:bone(root,.066,.070,m.pants),knee:oval(root,vec(0,0,0),[.075,.077,.077],m.pants)};
    legs.push(leg);
    arms.push({side,sleeve:bone(hips,.083,.060,m.jacket),elbow:oval(hips,vec(0,0,0),[.064,.063,.064],m.jacket),
      sleeveEnd:bone(hips,.061,.05,m.cuff),hand:oval(hips,vec(0,0,0),[.053,.059,.055],m.glove),
      shaft:bone(root,.009,.009,m.steel),grip:bone(root,.014,.016,m.pole),basket:oval(root,vec(0,0,0),[.031,.012,.031],m.pole)});
  }
  for(let row=0;row<phases;row++)for(let col=0;col<directions;col++){
    const turn=(col-3)/3,a=row*2*Math.PI/phases,swing=Math.sin(a);
    root.rotation.y=turn*1.03;
    hips.position.set(.054*turn,.023*Math.cos(2*a)-.053*Math.abs(turn),-.016*Math.abs(turn));
    hips.rotation.z=-.12*turn+.018*swing;head.rotation.y=-.13*turn;
    head.rotation.z=.046*turn+.018*Math.sin(a+.4);head.position.y=1.08+.012*Math.cos(2*a+.28);
    scarf.rotation.set(.18*swing,.19*Math.cos(a),.24*swing+.07);
    for(const l of legs){
      const side=l.side,push=side*swing;
      l.ski.position.set(side*(.127+.027*Math.abs(turn)),.018,side*turn*.135+push*.077);
      l.ski.rotation.y=side*.055;
      const ankle=l.ski.position.clone().add(vec(0,.135,-.005));
      const knee=vec(side*.125+.025*turn,.272+.026*push,.082+ankle.z);
      const hip=vec(side*.093+hips.position.x,.461+hips.position.y,-.04);
      l.knee.position.copy(knee);between(l.shin,ankle,knee);between(l.thigh,knee,hip);
    }
    for(const arm of arms){
      const side=arm.side,pump=side*swing;
      const shoulder=vec(side*.144,.690,-.006),elbow=vec(side*(.234+.015*pump),.571+.023*pump,-.040+.113*pump);
      const hand=vec(side*(.268+.048*side*turn),.467+.061*pump,.050+.158*pump);
      between(arm.sleeve,shoulder,elbow);arm.elbow.position.copy(elbow);between(arm.sleeveEnd,elbow,hand);arm.hand.position.copy(hand);
      hips.updateMatrix();const grip=hand.clone().applyMatrix4(hips.matrix);
      const tip=vec(side*(.384+.043*side*turn),.018+.04*Math.max(0,pump),-.14+.29*pump);
      between(arm.shaft,tip,grip);between(arm.grip,grip.clone().lerp(tip,.115),grip.clone().lerp(tip,-.032));
      arm.basket.position.copy(tip).lerp(grip,.07);
    }
    renderer.render(scene,camera);
    ctx.drawImage(renderer.domElement,col*tile,row*tile,tile,tile);
  }
  renderer.dispose();return atlas;
}
