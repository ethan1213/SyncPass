import {useEffect,useState} from 'react';
import {Link} from 'wouter';
import {useSession} from '../auth/SessionProvider';
import {request} from '../clients/api';
type Aviso={id:string;tallerId:number;titulo:string;mensaje:string;leida:boolean;programadaEn:string};
export default function NotificacionesPage(){
 const {getAccessTokenSilently}=useSession();
 const [rows,setRows]=useState<Aviso[]>([]),[error,setError]=useState('');
 useEffect(()=>{
  let active=true;
  async function load(){try{const token=await getAccessTokenSilently();const data=await request<Aviso[]>('/api/notificaciones',{token});if(active){setRows(data??[]);setError('');}}catch(e){if(active)setError((e as Error).message);}}
  void load();const timer=window.setInterval(load,20000);return()=>{active=false;window.clearInterval(timer);};
 },[]);
 async function leer(id:string){try{const token=await getAccessTokenSilently();await request('/api/notificaciones/'+id+'/leida',{method:'PUT',token});setRows(r=>r.map(x=>x.id===id?{...x,leida:true}:x));}catch(e){setError((e as Error).message);}}
 return <main className="contenedor" style={{paddingBlock:30}}><h1>Mis avisos</h1><p>Confirmaciones y recordatorios de tus inscripciones. Se actualizan mientras esta página está abierta.</p>{error&&<p role="alert">{error}</p>}{!rows.length&&!error&&<p>No tienes avisos por ahora.</p>}{rows.map(a=><article className="tarjeta-proyecto" key={a.id} style={{marginBlock:12,padding:16}}><h2>{a.titulo}</h2><p>{a.mensaje}</p><Link href={'/taller/'+a.tallerId}>Ver taller</Link>{!a.leida&&<button className="btn btn-secondary" onClick={()=>leer(a.id)}>Marcar como leído</button>}</article>)}</main>;
}
